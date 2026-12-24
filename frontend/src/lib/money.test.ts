import { describe, expect, it } from 'vitest';
import { centsToInput, formatMoney, parseMoneyToCents } from './money';

describe('formatMoney', () => {
  it('formats minor units as currency', () => {
    expect(formatMoney(1999, 'USD')).toBe('$19.99');
    expect(formatMoney(0, 'USD')).toBe('$0.00');
    expect(formatMoney(123456, 'USD')).toBe('$1,234.56');
  });
});

describe('parseMoneyToCents', () => {
  it.each([
    ['19.99', 1999],
    ['19.9', 1990],
    ['19', 1900],
    ['0.07', 7],
    ['  4.50 ', 450],
    ['1.10', 110], // 1.1 * 100 is 110.00000000000001 in floating point
    ['4.35', 435], // 4.35 * 100 is 434.99999999999994 in floating point
  ])('parses %s without floating point drift', (input, cents) => {
    expect(parseMoneyToCents(input)).toBe(cents);
  });

  it.each(['', 'abc', '-1', '1.999', '1,50', '1e3', '.5.'])('rejects %j', (input) => {
    expect(parseMoneyToCents(input)).toBeNull();
  });
});

describe('centsToInput', () => {
  it('round-trips through parseMoneyToCents', () => {
    expect(centsToInput(1990)).toBe('19.90');
    expect(parseMoneyToCents(centsToInput(435))).toBe(435);
  });
});
