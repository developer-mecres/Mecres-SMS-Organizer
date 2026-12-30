import test from "node:test";
import assert from "node:assert/strict";
import { cleanName, consensus, networksOf, parseVotes } from "../src/core/rules.js";

test("numbers that could identify someone are refused", () => {
  for (const bad of ["9876543210@upi", "98-765-43210", "a/c xx123456", "www.example.com", "x", "a".repeat(61), "<script>", 7]) {
    assert.equal(cleanName(bad), null, String(bad));
  }
  assert.equal(cleanName("  Cafe   NOIR 24 "), "cafe noir 24");
  assert.equal(cleanName("cafenoir@okbank"), "cafenoir@okbank");
});

test("only the known fields are kept", () => {
  const votes = parseVotes({ votes: [{ vendor: "Cafe", sellerId: "cafe@bank", rail: "UPI", category: "food_dining", amount: 250, account: "1234" }] });
  // [entry] ties both names to the one vote the app sent (one contribution for the daily limit).
  assert.deepEqual(votes, [{ name: "cafe", rail: "UPI", category: "food_dining", entry: 0 }, { name: "cafe@bank", rail: "UPI", category: "food_dining", entry: 0 }]);
});

test("bad requests are refused", () => {
  for (const body of [null, {}, { votes: [] }, { votes: Array(21).fill({ vendor: "cafe", rail: "UPI", category: "other" }) },
    { votes: [{ vendor: "cafe", rail: "WIRE", category: "other" }] }, { votes: [{ vendor: "cafe", rail: "UPI", category: "transfer" }] }]) {
    assert.equal(parseVotes(body), null);
  }
});

test("published only with three voters and a majority", () => {
  const row = (name, category, voters) => ({ name, rail: "UPI", category, voters });
  assert.deepEqual(consensus([row("a", "bills", 2)]), []);
  assert.deepEqual(consensus([row("b", "bills", 3), row("b", "travel", 3)]), []);
  assert.deepEqual(consensus([row("c", "bills", 3), row("c", "travel", 1)]), [["c", "UPI", "bills"]]);
});

test("one subscriber counts as one network", () => {
  assert.equal(networksOf("203.0.113.7").wide, networksOf("203.0.113.200").wide);
  assert.equal(networksOf("2001:db8:1:2::9").narrow, networksOf("2001:0db8:0001:0002:ffff:0:0:1").narrow);
  // IPv6: a /64 is one home or one phone, so it is the network that is counted (Arif, 29 Dec 2026).
  assert.equal(networksOf("2001:db8:1:2::9").wide, networksOf("2001:db8:1:2:ffff::1").wide);
  assert.notEqual(networksOf("2001:db8:1:2::9").wide, networksOf("2001:db8:1:ffff::1").wide);
  assert.notEqual(networksOf("2001:db8:1::1").wide, networksOf("2001:db8:2::1").wide);
});

test("the new spending categories are accepted; income, transfer and ignore never are", () => {
  for (const category of ["housing", "loans_emi", "insurance", "education", "children", "gifts_donations", "taxes_fees",
    "cash_atm", "personal_care", "fitness", "pets", "business", "investment", "travel"]) {
    assert.ok(parseVotes({ votes: [{ vendor: "Some Shop", rail: "UPI", category }] }), category);
  }
  for (const category of ["income", "transfer", "ignore"]) {
    assert.equal(parseVotes({ votes: [{ vendor: "Some Shop", rail: "UPI", category }] }), null, category);
  }
});
