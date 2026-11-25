export type TemplatePart = { text: string } | { slot: string };

/** A sentence with `{slot}` markers cut into its text and slots, so a screen can put a link in a slot. */
export function templateParts(template: string): TemplatePart[] {
  return template
    .split(/(\{\w+\})/)
    .filter((piece) => piece !== '')
    .map((piece) => (/^\{\w+\}$/.test(piece) ? { slot: piece.slice(1, -1) } : { text: piece }));
}

/** The sentence as plain text, each `{slot}` replaced. */
export function fillTemplate(template: string, values: Record<string, string>): string {
  return template.replace(/\{(\w+)\}/g, (marker, name: string) => values[name] ?? marker);
}
