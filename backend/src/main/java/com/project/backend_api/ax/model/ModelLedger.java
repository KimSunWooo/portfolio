package com.project.backend_api.ax.model;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.project.backend_api.ax.model.ModelProfiles.Candidate;
import static com.project.backend_api.ax.model.ModelProfiles.TaskRequirements;

final class ModelLedger {
    private static final ToolOutcome UNCONFIRMED = new ToolOutcome("RESULT_UNCONFIRMED", null);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    ModelLedger(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    record Root(long owner, UUID id, long epoch, Instant deadline) {
        Root {
            if (owner <= 0 || epoch < 0) throw new IllegalArgumentException("INVALID_MODEL_ROOT");
            Objects.requireNonNull(id);
            Objects.requireNonNull(deadline);
        }

        String key() { return id.toString(); }
    }

    record Key(Root root, String request) {
        Key {
            validateKey(request);
        }
    }

    enum State { RESERVED, SENDING, UNKNOWN, SETTLED, VOID }
    enum Resolution {
        COMPLETED, EFFECT_FREE_RETRYABLE, PROVED_NOT_SENT, PROVED_NOT_SENT_RETRYABLE, RESERVE_VOID;

        boolean noSend() { return this == PROVED_NOT_SENT || this == PROVED_NOT_SENT_RETRYABLE; }
        boolean retryable() { return this == EFFECT_FREE_RETRYABLE || this == PROVED_NOT_SENT_RETRYABLE; }
    }

    record Receipt(Resolution resolution, String proof, ModelBudget usage) {
        Receipt {
            if (resolution == null) {
                if (proof != null || usage != null) throw new IllegalArgumentException("UNCERTAIN_HAS_RECEIPT");
            } else {
                validateKey(proof);
                if (resolution == Resolution.RESERVE_VOID
                        || (resolution.noSend() && usage != null)
                        || (usage != null && usage.calls() != 1)) {
                    throw new IllegalArgumentException("INVALID_RECEIPT");
                }
            }
        }

        static Receipt uncertain() { return new Receipt(null, null, null); }
    }

    record Dispatch(int ordinal, String fallbackOf, String hash, String profileId, String profileBinding,
                    List<String> fallbackBindings, String routing, long epoch, State state,
                    boolean slotHeld, ModelBudget upper, ModelBudget actual, Resolution resolution, String proof,
                    String actionHash, String actionCode, String projection) {}
    record Capacity(Instant now, ModelBudget remaining, int slots) {}
    record ToolOutcome(String code, String projection) {}
    record Routing(Candidate candidate, List<String> fallbackBindings, String reasons) {}
    record Preparation(Dispatch dispatch, ToolOutcome terminal, String routing) {}

    private record Terminal(String request, String hash, ToolOutcome result, String routing) {}

    private record Account(long epoch, Instant deadline, boolean active, int dispatchNo, ModelBudget cap,
                           ModelBudget spent, ModelBudget held, ModelBudget debt, int slotCap, int slots) {
        ModelBudget remaining() {
            if (!debt.equals(ModelBudget.ZERO)) return ModelBudget.ZERO;
            return cap.minus(spent).minus(held);
        }
    }

    private record Accounts(Account user, Account root, Instant now) {
        Capacity capacity(ModelBudget experimentLimit, ModelBudget reserved) {
            ModelBudget userRemaining = user.remaining();
            ModelBudget rootRemaining = root.remaining();
            if (user.debt().equals(ModelBudget.ZERO) && root.debt().equals(ModelBudget.ZERO)) {
                if (experimentLimit != null) {
                    ModelBudget rootExposure = root.cap().minus(rootRemaining).minus(reserved);
                    rootRemaining = rootRemaining.plus(reserved).min(experimentLimit.remainingAfter(rootExposure));
                } else {
                    rootRemaining = rootRemaining.plus(reserved);
                }
                userRemaining = userRemaining.plus(reserved);
            }
            int ownedSlot = reserved.equals(ModelBudget.ZERO) ? 0 : 1;
            return new Capacity(now, userRemaining.min(rootRemaining),
                    Math.min(user.slotCap() - user.slots(), root.slotCap() - root.slots()) + ownedSlot);
        }

        boolean active(Root requested) {
            return user.active() && root.active() && user.epoch() == requested.epoch()
                    && root.epoch() == requested.epoch() && now.isBefore(root.deadline())
                    && root.deadline().equals(Instant.ofEpochMilli(requested.deadline().toEpochMilli()));
        }
    }

    void openUser(long owner, long epoch, ModelBudget cap, int slots) {
        insertAccount(owner, "", epoch, null, cap, slots);
    }

    void openRoot(Root root, ModelBudget cap, int slots) {
        transaction.executeWithoutResult(status -> {
            Account user = lockAccount(root.owner(), "");
            require(user.active() && user.epoch() == root.epoch(), "MODEL_AUTHORITY");
            insertAccount(root.owner(), root.key(), root.epoch(), root.deadline().toEpochMilli(), cap, slots);
        });
    }

    Capacity capacity(Root root) {
        return transaction.execute(status -> {
            Accounts accounts = lockAccounts(root);
            require(accounts.active(root), "MODEL_AUTHORITY");
            return accounts.capacity(null, ModelBudget.ZERO);
        });
    }

    void revoke(long owner, long nextEpoch) {
        transaction.executeWithoutResult(status -> {
            Account user = lockAccount(owner, "");
            require(nextEpoch > user.epoch(), "MODEL_EPOCH");
            jdbc.update("UPDATE ax_model_account SET epoch=? WHERE owner_id=? AND root_key=''", nextEpoch, owner);
        });
    }

    void cancel(Root root) {
        transaction.executeWithoutResult(status -> {
            lockAccounts(root);
            jdbc.update("UPDATE ax_model_account SET active=FALSE WHERE owner_id=? AND root_key=?",
                    root.owner(), root.key());
        });
    }

    Dispatch lookup(Key key) {
        return find(key);
    }

    Dispatch reserve(Key key, String hash, Candidate candidate, String fallbackOf) {
        return transaction.execute(status -> {
            Accounts accounts = lockAccounts(key.root());
            Dispatch existing = find(key);
            if (existing != null) {
                verifyRequest(key, hash, fallbackOf, existing);
                require(existing.profileBinding().equals(candidate.profile().binding())
                        && existing.upper().equals(candidate.measurement().upper()), "MODEL_DISPATCH_CONFLICT");
                return existing;
            }
            require(terminal(key.root()) == null, "MODEL_ROOT_ALREADY_DISPATCHED");
            require(accounts.active(key.root()), "MODEL_AUTHORITY");
            return insertReservation(key, accounts, hash, candidate, fallbackOf, List.of(), "[]", null);
        });
    }

    Preparation prepare(Key key, String hash, String fallbackOf, TaskRequirements requirements, ModelBudget limit,
                        Function<Capacity, Routing> choose, Supplier<ToolOutcome> whenUnavailable) {
        return transaction.execute(status -> {
            Root root = key.root();
            Accounts accounts = lockAccounts(root);
            Dispatch existing = find(key);
            if (existing != null) {
                verifyRequest(key, hash, fallbackOf, existing);
                return new Preparation(existing, null, existing.routing());
            }
            require(accounts.active(root), "MODEL_AUTHORITY");
            Terminal finalDecision = terminal(root);
            if (finalDecision != null) {
                require(finalDecision.request().equals(key.request()), "MODEL_ROOT_ALREADY_DISPATCHED");
                require(finalDecision.hash().equals(hash), "MODEL_DISPATCH_CONFLICT");
                return new Preparation(null, finalDecision.result(), finalDecision.routing());
            }
            validateOrdinal(key, accounts, hash, fallbackOf);
            Routing routing = choose.apply(accounts.capacity(limit, ModelBudget.ZERO));
            if (routing.candidate() != null) {
                Dispatch reserved = insertReservation(key, accounts, hash, routing.candidate(), fallbackOf,
                        routing.fallbackBindings(), routing.reasons(), limit);
                return new Preparation(reserved, null, reserved.routing());
            }
            ToolOutcome result = whenUnavailable.get();
            jdbc.update("""
                    INSERT INTO ax_model_no_profile (owner_id,root_key,request_key,request_hash,
                        policy_version,schema_version,tool_version,fixture_hash,result_code,projection,routing_reasons)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    """, root.owner(), root.key(), key.request(), hash, requirements.policyVersion(),
                    requirements.schemaVersion(), requirements.toolVersion(), requirements.fixtureHash(),
                    result.code(), result.projection(), routing.reasons());
            Terminal saved = Objects.requireNonNull(terminal(root));
            return new Preparation(null, saved.result(), saved.routing());
        });
    }

    private Terminal terminal(Root root) {
        var rows = jdbc.query("""
                SELECT request_key,request_hash,result_code,projection,routing_reasons
                FROM ax_model_no_profile WHERE owner_id=? AND root_key=?
                """, (row, index) -> new Terminal(row.getString("request_key"), row.getString("request_hash"),
                new ToolOutcome(row.getString("result_code"), row.getString("projection")),
                row.getString("routing_reasons")), root.owner(), root.key());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void verifyRequest(Key key, String hash, String fallbackOf, Dispatch existing) {
        require(existing.hash().equals(hash) && Objects.equals(existing.fallbackOf(), fallbackOf)
                && existing.epoch() == key.root().epoch(), "MODEL_DISPATCH_CONFLICT");
    }

    private int validateOrdinal(Key key, Accounts accounts, String hash, String fallbackOf) {
        int ordinal = accounts.root().dispatchNo() + 1;
        if (fallbackOf == null) {
            require(ordinal == 1, "MODEL_ROOT_ALREADY_DISPATCHED");
        } else {
            Dispatch previous = find(new Key(key.root(), fallbackOf));
            require(ordinal == 2 && previous != null && previous.ordinal() == 1
                    && previous.hash().equals(hash) && previous.epoch() == key.root().epoch()
                    && !previous.slotHeld() && previous.resolution() != null
                    && previous.resolution().retryable() && !previous.fallbackBindings().isEmpty(),
                    "MODEL_FALLBACK");
        }
        return ordinal;
    }

    private Dispatch insertReservation(Key key, Accounts accounts, String hash, Candidate candidate, String fallbackOf,
                                       List<String> fallbackBindings, String reasons, ModelBudget limit) {
        var profile = candidate.profile();
        var contract = new Contract(profile.id(), profile.binding(), profile.profileVersion(), profile.priceVersion(),
                profile.policyVersion(), profile.schemaVersion(), profile.toolVersion(), profile.fixtureHash());
        return insertReservation(key, accounts, hash, contract, candidate.measurement().upper(),
                fallbackOf, fallbackBindings, reasons, limit);
    }

    private record Contract(String profileId, String binding, String profileVersion, String priceVersion,
                            String policy, String schema, String tool, String fixture) {}

    private Dispatch insertReservation(Key key, Accounts accounts, String hash, Contract contract, ModelBudget upper,
                                       String fallbackOf, List<String> fallbackBindings, String reasons,
                                       ModelBudget limit) {
        Root root = key.root();
        Capacity capacity = accounts.capacity(limit, ModelBudget.ZERO);
        require(upper.calls() == 1 && capacity.remaining().covers(upper), "MODEL_BUDGET");
        require(capacity.slots() > 0, "MODEL_SLOT");
        int ordinal = validateOrdinal(key, accounts, hash, fallbackOf);
        if (fallbackOf != null) {
            Dispatch previous = required(new Key(root, fallbackOf));
            require(!previous.profileId().equals(contract.profileId()) && previous.fallbackBindings().contains(contract.binding())
                    && fallbackBindings.isEmpty(), "MODEL_FALLBACK");
        }
        hold(accounts, root, upper);
        jdbc.update("UPDATE ax_model_account SET dispatch_no=? WHERE owner_id=? AND root_key=?",
                ordinal, root.owner(), root.key());
        jdbc.update("""
                INSERT INTO ax_model_dispatch (owner_id,root_key,request_key,dispatch_no,fallback_of,request_hash,
                    profile_id,profile_binding,fallback_bindings,profile_version,price_version,policy_version,schema_version,
                    tool_version,fixture_hash,routing_reasons,epoch,state,
                    reserved_calls,reserved_input,reserved_output,reserved_micros)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'RESERVED',?,?,?,?)
                """, root.owner(), root.key(), key.request(), ordinal, fallbackOf, hash, contract.profileId(), contract.binding(),
                SalesModelProtocol.json(fallbackBindings), contract.profileVersion(), contract.priceVersion(),
                contract.policy(), contract.schema(), contract.tool(), contract.fixture(), reasons,
                root.epoch(), upper.calls(), upper.inputTokens(), upper.outputTokens(), upper.micros());
        return required(key);
    }

    private static final String LIVE_PROFILE = "luna-synthetic-bootstrap";
    private static final String LIVE_POLICY = "synthetic-sales-live.v1";

    record LiveEvidence(String approval, String proof, List<String> calls, String argumentBinding,
                        String servedModel, String servedTier,
                        ResponsesHttp.Usage usage) {
        LiveEvidence {
            calls = List.copyOf(calls);
        }

        String receiptBinding() {
            return SalesModelProtocol.hash("live-receipt|" + SalesModelProtocol.json(
                    new LiveEvidence(approval, proof, calls, argumentBinding, servedModel, servedTier, null)));
        }

        String usageBinding() {
            return usage == null ? null : SalesModelProtocol.hash("live-usage|" + SalesModelProtocol.json(usage));
        }
    }

    Dispatch reserveLive(Key key, String hash, LiveApproval.Loaded approved) {
        return transaction.execute(status -> {
            Root root = key.root();
            var approval = approved.approval();
            ModelBudget cap = approval.cap();
            ensureAccount(root.owner(), "", root.epoch(), null, cap, 1);
            Account user = lockAccount(root.owner(), "");
            require(user.active() && user.epoch() == root.epoch() && user.cap().equals(cap) && user.slotCap() == 1,
                    "MODEL_AUTHORITY");
            ensureAccount(root.owner(), root.key(), root.epoch(), root.deadline().toEpochMilli(), ResponsesHttp.UPPER, 1);
            Accounts accounts = lockAccounts(root);
            require(accounts.active(root), "MODEL_AUTHORITY");
            Dispatch existing = find(key);
            if (existing != null) {
                verifyRequest(key, hash, null, existing);
                require(existing.profileBinding().equals(approved.digest()) && existing.upper().equals(ResponsesHttp.UPPER),
                        "MODEL_DISPATCH_CONFLICT");
                return existing;
            }
            require(terminal(root) == null, "MODEL_ROOT_ALREADY_DISPATCHED");
            var contract = new Contract(LIVE_PROFILE, approved.digest(), approval.profileVersion(), approval.priceVersion(),
                    LIVE_POLICY, approval.schemaVersion(), approval.toolVersion(), approval.fixtureHash());
            var evidence = new LiveEvidence(approved.digest(), null, List.of(), null, null, null, null);
            return insertReservation(key, accounts, hash, contract, ResponsesHttp.UPPER, null, List.of(),
                    SalesModelProtocol.json(evidence), cap);
        });
    }

    Dispatch completeLive(Key key, LiveEvidence evidence, String actionHash, Supplier<ToolOutcome> action) {
        return transaction.execute(status -> {
            Root root = key.root();
            Accounts accounts = lockAccounts(root);
            Dispatch before = required(key);
            require(LIVE_PROFILE.equals(before.profileId()) && before.profileBinding().equals(evidence.approval()),
                    "MODEL_DISPATCH_CONFLICT");
            require(before.state() == State.SENDING || before.state() == State.UNKNOWN || before.state() == State.SETTLED,
                    "MODEL_RECEIPT_STATE");
            require(evidence.proof() != null && LiveSalesEvaluation.isHash(evidence.argumentBinding()), "MODEL_RECEIPT_STATE");
            // The approved owner row remains locked. A locking read observes receipts committed by earlier holders.
            var prior = jdbc.query("""
                    SELECT proof_key,routing_reasons FROM ax_model_dispatch
                    WHERE owner_id=? AND profile_id=? AND proof_key IS NOT NULL
                        AND (root_key<>? OR request_key<>?) FOR UPDATE
                    """, (row, index) -> SalesModelProtocol.decode(row.getString("routing_reasons"), LiveEvidence.class),
                    root.owner(), LIVE_PROFILE, root.key(), key.request());
            for (LiveEvidence other : prior) {
                require(!evidence.proof().equals(other.proof())
                        && evidence.calls().stream().noneMatch(other.calls()::contains), "MODEL_RECEIPT_CONFLICT");
            }
            if (before.proof() != null) {
                LiveEvidence saved = SalesModelProtocol.decode(before.routing(), LiveEvidence.class);
                require(saved.approval().equals(evidence.approval()) && saved.proof().equals(evidence.proof())
                        && saved.calls().equals(evidence.calls()) && saved.argumentBinding().equals(evidence.argumentBinding())
                        && Objects.equals(saved.servedModel(), evidence.servedModel())
                        && Objects.equals(saved.servedTier(), evidence.servedTier())
                        && (saved.usage() == null || saved.usage().equals(evidence.usage())), "MODEL_RECEIPT_CONFLICT");
            }
            var receipt = new Receipt(Resolution.COMPLETED, evidence.proof(),
                    evidence.usage() == null ? null : evidence.usage().actual());
            reconcileLocked(key, accounts, before, receipt);
            if (before.state() == State.SENDING) {
                ToolOutcome outcome = accounts.active(root) ? action.get() : new ToolOutcome("MODEL_AUTHORITY", null);
                saveAction(key, actionHash, outcome);
            } else if (before.actionHash() != null && before.actual() != null) {
                replayLocked(accounts, root, before, actionHash);
            } else if (before.actionCode() == null) {
                saveAction(key, null, UNCONFIRMED);
            }
            jdbc.update("""
                    UPDATE ax_model_dispatch SET routing_reasons=? WHERE owner_id=? AND root_key=? AND request_key=?
                    """, SalesModelProtocol.json(evidence), root.owner(), root.key(), key.request());
            return required(key);
        });
    }

    private void ensureAccount(long owner, String root, long epoch, Long deadline, ModelBudget cap, int slots) {
        jdbc.update("""
                INSERT INTO ax_model_account
                    (owner_id,root_key,epoch,deadline_ms,cap_calls,cap_input,cap_output,cap_micros,slot_cap)
                VALUES (?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE owner_id=ax_model_account.owner_id
                """, owner, root, epoch, deadline, cap.calls(), cap.inputTokens(), cap.outputTokens(), cap.micros(), slots);
    }

    boolean beginSend(Key key, Function<Capacity, Boolean> stillEligible) {
        return beginSend(key, null, stillEligible);
    }

    boolean beginSend(Key key, ModelBudget limit, Function<Capacity, Boolean> stillEligible) {
        Root root = key.root();
        return Boolean.TRUE.equals(transaction.execute(status -> {
            Accounts accounts = lockAccounts(root);
            Dispatch dispatch = required(key);
            require(dispatch.epoch() == root.epoch(), "MODEL_DISPATCH_CONFLICT");
            if (dispatch.state() != State.RESERVED) return false;

            // The reservation already owns its slot and upper bound. Include them in the recheck.
            Capacity capacity = accounts.capacity(limit, dispatch.upper());
            if (!accounts.active(root) || !dispatch.slotHeld() || !capacity.remaining().covers(dispatch.upper())
                    || capacity.slots() <= 0 || !stillEligible.apply(capacity)) {
                voidReserve(key, accounts, dispatch);
                return false;
            }
            jdbc.update("UPDATE ax_model_dispatch SET state='SENDING' WHERE owner_id=? AND root_key=? AND request_key=?",
                    root.owner(), root.key(), key.request());
            return true;
        }));
    }

    Dispatch voidLiveBeforeTransport(Key key, String approvalDigest) {
        return transaction.execute(status -> {
            Accounts accounts = lockAccounts(key.root());
            Dispatch dispatch = required(key);
            require(LIVE_PROFILE.equals(dispatch.profileId()) && approvalDigest.equals(dispatch.profileBinding())
                    && dispatch.epoch() == key.root().epoch(), "MODEL_DISPATCH_CONFLICT");
            if (dispatch.state() == State.VOID && dispatch.resolution() == Resolution.RESERVE_VOID) return dispatch;
            require((dispatch.state() == State.RESERVED || dispatch.state() == State.SENDING)
                    && dispatch.proof() == null && dispatch.actual() == null, "MODEL_RECEIPT_STATE");
            voidReserve(key, accounts, dispatch);
            return required(key);
        });
    }

    void releaseUnsent(Key key) {
        transaction.executeWithoutResult(status -> {
            Accounts accounts = lockAccounts(key.root());
            Dispatch dispatch = required(key);
            require(dispatch.epoch() == key.root().epoch(), "MODEL_DISPATCH_CONFLICT");
            if (dispatch.state() == State.RESERVED) voidReserve(key, accounts, dispatch);
        });
    }

    Dispatch reconcile(Key key, Receipt receipt) {
        return transaction.execute(status -> {
            Root root = key.root();
            Accounts accounts = lockAccounts(root);
            Dispatch dispatch = required(key);
            reconcileLocked(key, accounts, dispatch, receipt);
            if (receipt.resolution() == Resolution.COMPLETED && dispatch.actionCode() == null) {
                saveAction(key, null, UNCONFIRMED);
            }
            return required(key);
        });
    }

    Dispatch complete(Key key, Receipt receipt, String hash, Supplier<ToolOutcome> action) {
        require(receipt.resolution() == Resolution.COMPLETED, "MODEL_TOOL_STATE");
        return transaction.execute(status -> {
            Root root = key.root();
            Accounts accounts = lockAccounts(root);
            Dispatch before = required(key);
            reconcileLocked(key, accounts, before, receipt);
            if (before.state() == State.SENDING) {
                ToolOutcome outcome = accounts.active(root) ? action.get() : new ToolOutcome("MODEL_AUTHORITY", null);
                saveAction(key, hash, outcome);
            } else if (before.actionHash() != null) {
                replayLocked(accounts, root, before, hash);
            } else if (before.actionCode() == null) {
                saveAction(key, null, UNCONFIRMED);
            }
            return required(key);
        });
    }

    private void saveAction(Key key, String hash, ToolOutcome outcome) {
        jdbc.update("""
                UPDATE ax_model_dispatch SET action_hash=?,action_code=?,projected_result=?
                WHERE owner_id=? AND root_key=? AND request_key=?
                """, hash, outcome.code(), outcome.projection(), key.root().owner(), key.root().key(), key.request());
    }

    ToolOutcome replayAction(Key key, String hash) {
        return transaction.execute(status -> {
            Accounts accounts = lockAccounts(key.root());
            Dispatch dispatch = required(key);
            require(dispatch.epoch() == key.root().epoch() && dispatch.actionHash() != null, "MODEL_TOOL_STATE");
            return replayLocked(accounts, key.root(), dispatch, hash);
        });
    }

    private ToolOutcome replayLocked(Accounts accounts, Root root, Dispatch dispatch, String hash) {
        require(dispatch.actionHash().equals(hash), "MODEL_ACTION_CONFLICT");
        if (dispatch.projection() != null) require(accounts.active(root), "MODEL_AUTHORITY");
        return new ToolOutcome(dispatch.actionCode(), dispatch.projection());
    }

    private void reconcileLocked(Key key, Accounts accounts, Dispatch dispatch, Receipt receipt) {
        Root root = key.root();
        require(dispatch.epoch() == root.epoch() && dispatch.state() != State.RESERVED
                && dispatch.resolution() != Resolution.RESERVE_VOID, "MODEL_RECEIPT_STATE");
        if (receipt.resolution() == null) {
            if (dispatch.state() == State.SENDING) {
                jdbc.update("""
                        UPDATE ax_model_dispatch SET state='UNKNOWN'
                        WHERE owner_id=? AND root_key=? AND request_key=?
                        """, root.owner(), root.key(), key.request());
            }
            return;
        }
        if (dispatch.resolution() != null) {
            require(dispatch.resolution() == receipt.resolution() && dispatch.proof().equals(receipt.proof()),
                    "MODEL_RECEIPT_CONFLICT");
        }
        ModelBudget actual = receipt.resolution().noSend()
                ? new ModelBudget(1, 0, 0, 0) : receipt.usage();
        if (dispatch.actual() != null) {
            require(actual == null || dispatch.actual().equals(actual), "MODEL_USAGE_CONFLICT");
        } else {
            settle(key, accounts, dispatch, receipt.resolution(), receipt.proof(), actual);
        }
    }

    private void voidReserve(Key key, Accounts accounts, Dispatch dispatch) {
        settle(key, accounts, dispatch, Resolution.RESERVE_VOID, "reserved", ModelBudget.ZERO);
    }

    private void settle(Key key, Accounts accounts, Dispatch dispatch, Resolution resolution, String proof,
                        ModelBudget actual) {
        Root root = key.root();
        applySettlement(root, "", accounts.user(), dispatch, actual);
        applySettlement(root, root.key(), accounts.root(), dispatch, actual);
        State state = switch (resolution) {
            case RESERVE_VOID, PROVED_NOT_SENT, PROVED_NOT_SENT_RETRYABLE -> State.VOID;
            default -> actual == null ? State.UNKNOWN : State.SETTLED;
        };
        jdbc.update("""
                UPDATE ax_model_dispatch SET state=?,slot_held=FALSE,resolution=?,proof_key=?,
                    actual_calls=?,actual_input=?,actual_output=?,actual_micros=?
                WHERE owner_id=? AND root_key=? AND request_key=?
                """, state.name(), resolution.name(), proof, actual == null ? null : actual.calls(),
                actual == null ? null : actual.inputTokens(), actual == null ? null : actual.outputTokens(),
                actual == null ? null : actual.micros(), root.owner(), root.key(), key.request());
    }

    private void applySettlement(Root root, String account, Account balance, Dispatch dispatch, ModelBudget actual) {
        ModelBudget within = actual == null ? ModelBudget.ZERO : actual.min(dispatch.upper());
        ModelBudget spent = balance.spent().plus(within);
        ModelBudget debt = actual == null ? balance.debt() : balance.debt().plus(actual.minus(within));
        ModelBudget held = actual == null ? balance.held() : balance.held().minus(dispatch.upper());
        int slots = balance.slots() - (dispatch.slotHeld() ? 1 : 0);
        updateBalances(root.owner(), account, spent, held, debt, slots);
    }

    private void hold(Accounts accounts, Root root, ModelBudget upper) {
        Account user = accounts.user();
        Account task = accounts.root();
        updateBalances(root.owner(), "", user.spent(), user.held().plus(upper), user.debt(), user.slots() + 1);
        updateBalances(root.owner(), root.key(), task.spent(), task.held().plus(upper), task.debt(),
                task.slots() + 1);
    }

    private void updateBalances(long owner, String rootKey, ModelBudget spent, ModelBudget held, ModelBudget debt,
                                int slots) {
        List<Object> args = new ArrayList<>();
        for (ModelBudget budget : List.of(spent, held, debt)) {
            args.addAll(List.of(budget.calls(), budget.inputTokens(), budget.outputTokens(), budget.micros()));
        }
        args.addAll(List.of(slots, owner, rootKey));
        jdbc.update("""
                UPDATE ax_model_account SET spent_calls=?,spent_input=?,spent_output=?,spent_micros=?,
                    held_calls=?,held_input=?,held_output=?,held_micros=?,
                    debt_calls=?,debt_input=?,debt_output=?,debt_micros=?,slots=?
                WHERE owner_id=? AND root_key=?
                """, args.toArray());
    }

    private Accounts lockAccounts(Root root) {
        Account user = lockAccount(root.owner(), "");
        Account task = lockAccount(root.owner(), root.key());
        Long now = jdbc.queryForObject("""
                SELECT TIMESTAMPDIFF(MICROSECOND,'1970-01-01 00:00:00',UTC_TIMESTAMP(6)) DIV 1000
                """, Long.class);
        return new Accounts(user, task, Instant.ofEpochMilli(Objects.requireNonNull(now)));
    }

    private Account lockAccount(long owner, String rootKey) {
        var results = jdbc.query("""
                SELECT * FROM ax_model_account WHERE owner_id=? AND root_key=? FOR UPDATE
                """, (row, index) -> {
            Long deadline = row.getObject("deadline_ms", Long.class);
            return new Account(row.getLong("epoch"), deadline == null ? null : Instant.ofEpochMilli(deadline),
                    row.getBoolean("active"), row.getInt("dispatch_no"), budget(row, "cap"), budget(row, "spent"),
                    budget(row, "held"), budget(row, "debt"), row.getInt("slot_cap"), row.getInt("slots"));
        }, owner, rootKey);
        require(!results.isEmpty(), "MODEL_ACCOUNT_ABSENT");
        return results.getFirst();
    }

    private void insertAccount(long owner, String root, long epoch, Long deadline, ModelBudget cap, int slots) {
        jdbc.update("""
                INSERT INTO ax_model_account
                    (owner_id,root_key,epoch,deadline_ms,cap_calls,cap_input,cap_output,cap_micros,slot_cap)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, owner, root, epoch, deadline, cap.calls(), cap.inputTokens(), cap.outputTokens(), cap.micros(),
                slots);
    }

    private Dispatch required(Key key) {
        Dispatch dispatch = find(key);
        require(dispatch != null, "MODEL_DISPATCH_ABSENT");
        return dispatch;
    }

    Dispatch lookupForAccounting(Key key) {
        return find(key, """
                SELECT dispatch_no,fallback_of,request_hash,profile_id,profile_binding,fallback_bindings,
                       routing_reasons,epoch,state,slot_held,reserved_calls,reserved_input,reserved_output,reserved_micros,
                       actual_calls,actual_input,actual_output,actual_micros,resolution,proof_key,action_hash,action_code,
                       NULL AS projected_result
                FROM ax_model_dispatch WHERE owner_id=? AND root_key=? AND request_key=?
                """);
    }

    private Dispatch find(Key key) {
        return find(key, "SELECT * FROM ax_model_dispatch WHERE owner_id=? AND root_key=? AND request_key=?");
    }

    private Dispatch find(Key key, String query) {
        var rows = jdbc.query(query, (row, index) -> {
            String resolution = row.getString("resolution");
            return new Dispatch(row.getInt("dispatch_no"), row.getString("fallback_of"), row.getString("request_hash"),
                    row.getString("profile_id"), row.getString("profile_binding"), bindings(row),
                    row.getString("routing_reasons"),
                    row.getLong("epoch"), State.valueOf(row.getString("state")), row.getBoolean("slot_held"), budget(row, "reserved"),
                    row.getObject("actual_calls") == null ? null : budget(row, "actual"),
                    resolution == null ? null : Resolution.valueOf(resolution), row.getString("proof_key"),
                    row.getString("action_hash"), row.getString("action_code"), row.getString("projected_result"));
        }, key.root().owner(), key.root().key(), key.request());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static List<String> bindings(ResultSet row) throws SQLException {
        var bindings = new ArrayList<String>();
        for (var value : SalesModelProtocol.tree(row.getString("fallback_bindings"))) bindings.add(value.asString());
        return List.copyOf(bindings);
    }

    private static ModelBudget budget(ResultSet row, String prefix) throws SQLException {
        return new ModelBudget(row.getLong(prefix + "_calls"), row.getLong(prefix + "_input"),
                row.getLong(prefix + "_output"), row.getLong(prefix + "_micros"));
    }

    private static void validateKey(String key) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("MODEL_KEY");
    }

    private static void require(boolean predicate, String reason) {
        if (!predicate) throw new Rejected(reason);
    }

    static final class Rejected extends RuntimeException {
        Rejected(String reason) { super(reason); }
    }
}
