import assert from 'node:assert/strict'
import test from 'node:test'
import { heatLevel, overageLabel } from '../src/utils/calendar.js'

test('fractional overruns show actual percentages without <1% or +0%', () => {
  assert.equal(overageLabel(10001, 10000), '+0.01%')
  assert.equal(overageLabel(10050, 10000), '+0.5%')
  assert.equal(overageLabel(100001, 100000), '+0.001%')
  assert.equal(overageLabel(12345, 10000), '+23.45%')
  assert.equal(overageLabel(20000, 10000), '+100%')
})

test('every supported positive overrun has a label and an over-budget heat color', () => {
  for (const budget of [1, 0.1, 2000000 / 31, 1e9, 999999999999999]) {
    for (const amount of [Math.floor(budget) + 1, budget * 1.00001, budget * 2]) {
      if (amount <= budget) continue
      const label = overageLabel(amount, budget)
      assert.match(label, /^\+\d+(?:\.\d+)?%$/)
      assert.ok(Number(label.slice(1, -1)) > 0, `${amount}/${budget}: ${label}`)
      assert.ok(heatLevel(amount, budget) >= 5)
    }
  }
})

test('exact budget, refunds, missing targets and non-finite values never show a false overrun', () => {
  for (const [amount, budget] of [
    [10000, 10000],
    [9999, 10000],
    [-5000, 10000],
    [0, 10000],
    [10000, 0],
    [10000, undefined],
    [Infinity, 10],
    [10, Infinity],
    [NaN, 10],
  ]) {
    assert.equal(overageLabel(amount, budget), '')
    assert.ok(heatLevel(amount, budget) <= 4)
  }
  assert.equal(overageLabel(64516, 2000000 / 31), '')
  assert.equal(overageLabel(64517, 2000000 / 31), '+0.0014%')
})
