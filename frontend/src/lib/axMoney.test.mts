import assert from "node:assert/strict";
import { test } from "node:test";
import { formatAxWon } from "./axMoney.ts";

test("the sales report renders exact whole KRW values beyond Number's safe range", () => {
  assert.equal(formatAxWon("9007199254740993"), "9,007,199,254,740,993원");
  assert.equal(formatAxWon("9223372036854775807"), "9,223,372,036,854,775,807원");
  assert.equal(formatAxWon("0"), "0원");
});
