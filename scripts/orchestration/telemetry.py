"""Read the allowlisted metadata in Codex exec JSONL events."""

from collections import Counter
import datetime
import json
import re


TOKEN_FIELDS = ("input_tokens", "output_tokens", "cached_input_tokens", "reasoning_tokens")
TOOL_TYPES = {
    "command_execution", "dynamic_tool_call", "file_change", "image_generation", "mcp_tool_call", "web_search",
}
MAX_LINE = 1024 * 1024
MAX_TOOL_IDS = 4096
MAX_MESSAGE = 16 * 1024


def count(value):
    return value if type(value) is int and value >= 0 else None


def tokens_from_event(event):
    usage = event.get("usage")
    usage = usage if isinstance(usage, dict) else {}
    result = {field: count(usage.get(field)) for field in TOKEN_FIELDS}
    for key, field, nested in (("input_tokens_details", "cached_input_tokens", "cached_tokens"),
                               ("output_tokens_details", "reasoning_tokens", "reasoning_tokens")):
        details = usage.get(key)
        if result[field] is None and isinstance(details, dict):
            result[field] = count(details.get(nested))
    return result


class EventStream:
    def __init__(self):
        self.pending = bytearray()
        self.discard_line = False
        self.incomplete = False
        self.session = None
        self.tools = {}
        self.tools_unattributed = False
        self.turns = 0
        self.open_turn = False
        self.tokens = dict.fromkeys(TOKEN_FIELDS)
        self.message = ""
        self.diagnostic = ""
        self.turn_failed = False

    def feed(self, data):
        for index, part in enumerate(data.split(b"\n")):
            if index:
                if not self.discard_line and self.pending:
                    self.read_event(self.pending)
                self.pending.clear()
                self.discard_line = False
            if self.discard_line:
                continue
            if len(self.pending) + len(part) > MAX_LINE:
                self.pending.clear()
                self.discard_line = self.incomplete = True
            else:
                self.pending.extend(part)

    def finish(self):
        if self.pending and not self.discard_line:
            self.read_event(self.pending)
        self.pending.clear()

    def read_event(self, line):
        try:
            event = json.loads(line)
        except (UnicodeError, ValueError, RecursionError):
            self.incomplete = True
            return
        if not isinstance(event, dict):
            self.incomplete = True
            return
        kind = event.get("type")
        if not isinstance(kind, str) or not kind:
            self.incomplete = True
            return
        if kind == "thread.started":
            session = event.get("thread_id")
            if (isinstance(session, str) and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,127}", session)
                    and self.session in (None, session)):
                self.session = session
            else:
                self.incomplete = True
        elif kind == "turn.started":
            if self.open_turn:
                self.incomplete = True
            self.open_turn = True
        elif kind == "turn.completed":
            usage = event.get("usage")
            if not isinstance(usage, dict) or any(
                usage.get(field) is not None and count(usage[field]) is None for field in TOKEN_FIELDS
            ):
                self.incomplete = True
                return
            current = tokens_from_event(event)
            for field, value in current.items():
                previous = self.tokens[field]
                if self.turns == 0:
                    self.tokens[field] = value
                elif previous is None or value is None:
                    self.tokens[field] = None
                else:
                    self.tokens[field] = previous + value
            self.turns += 1
            self.open_turn = False
        elif kind in ("error", "turn.failed"):
            if kind == "turn.failed":
                self.turn_failed = True
            message = event.get("message")
            if isinstance(event.get("error"), dict):
                message = event["error"].get("message")
            if isinstance(message, str):
                self.diagnostic = (self.diagnostic + "\n" + message[:2048])[-4096:]
        elif kind in ("item.started", "item.updated", "item.completed"):
            item = event.get("item")
            if not isinstance(item, dict) or not isinstance(item.get("type"), str) or not item["type"]:
                self.incomplete = True
            elif kind != "item.updated":
                self.read_item(kind, item)

    @property
    def completed(self):
        return bool(self.session and self.turns and not self.open_turn and not self.incomplete and not self.turn_failed)

    def read_item(self, kind, item):
        item_type = item.get("type")
        if item_type == "agent_message" and kind == "item.completed" and isinstance(item.get("text"), str):
            self.message = item["text"][:MAX_MESSAGE]
        if not isinstance(item_type, str) or item_type not in TOOL_TYPES:
            return
        item_id = item.get("id")
        if (not isinstance(item_id, str) or not 0 < len(item_id) <= 128
                or (item_id not in self.tools and len(self.tools) >= MAX_TOOL_IDS)):
            self.tools_unattributed = True
        else:
            self.tools[item_id] = item_type

    def tool_calls(self):
        if self.incomplete or self.tools_unattributed or (not self.turns and not self.tools):
            return None
        return dict(Counter(self.tools.values()))


def usage_date(value):
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
        return datetime.datetime.combine(datetime.date.fromisoformat(value), datetime.time(), datetime.UTC)
    parsed = datetime.datetime.fromisoformat(value)
    if parsed.tzinfo is None:
        raise ValueError("시간은 날짜(YYYY-MM-DD, UTC) 또는 시간대가 포함된 ISO 8601을 사용하십시오.")
    return parsed.astimezone(datetime.UTC)


def aggregate(rows):
    totals = {}
    for field in TOKEN_FIELDS:
        values = [row["tokens"][field] for row in rows if row["tokens"][field] is not None]
        totals[field] = {"total": sum(values) if values else None, "observed_attempts": len(values)}
    durations = [row["duration_ms"] for row in rows if row["duration_ms"] is not None]
    tools = [row["tool_calls"] for row in rows if row["tool_calls"] is not None]
    tool_counts = Counter()
    for calls in tools:
        tool_counts.update(calls)
    return {"attempts": len(rows), "tokens": totals,
            "duration_ms": {"total": sum(durations) if durations else None, "observed_attempts": len(durations)},
            "tool_calls": {"total": sum(tool_counts.values()) if tools else None,
                           "by_type": dict(tool_counts) if tools else None, "observed_attempts": len(tools)},
            "fallback_attempts": sum(row["fallback"] is True for row in rows),
            "rework_attempts": sum(row["rework"] is not None and row["rework"] > 0 for row in rows),
            "outcomes": dict(Counter(row["status"] for row in rows)),
            "errors": dict(Counter(row["error"] for row in rows if row["error"] is not None)),
            "billing": {"subscriptions": dict(Counter(row["billing"] for row in rows if row["billing"])),
                        "api_cost_usd": None}}
