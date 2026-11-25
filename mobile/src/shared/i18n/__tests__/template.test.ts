import { fillTemplate, templateParts } from '../template';

describe('template', () => {
  it('splits a sentence around its slots, in the order the language puts them', () => {
    expect(templateParts('I accept the {terms} and {privacy}.')).toEqual([
      { text: 'I accept the ' },
      { slot: 'terms' },
      { text: ' and ' },
      { slot: 'privacy' },
      { text: '.' },
    ]);
    expect(templateParts('{privacy} și {terms}')).toEqual([{ slot: 'privacy' }, { text: ' și ' }, { slot: 'terms' }]);
  });

  it('fills the slots with plain text', () => {
    expect(fillTemplate('I accept the {terms} and {privacy}', { terms: 'Terms', privacy: 'Privacy Policy' })).toBe('I accept the Terms and Privacy Policy');
  });
});
