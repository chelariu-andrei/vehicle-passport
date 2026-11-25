/**
 * `"<n> <form>"` in Romanian: `one` for 1, `few` for 0 and for 1-19 modulo 100, `other` otherwise.
 * Pass `other` with its "de " already in it (`'de alimentări'`).
 */
export function roCount(n: number, one: string, few: string, other: string): string {
  const rest = n % 100;
  const form = n === 1 ? one : n === 0 || (rest >= 1 && rest <= 19) ? few : other;
  return `${n} ${form}`;
}
