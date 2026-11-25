const { defineConfig } = require('eslint/config');
const expo = require('eslint-config-expo/flat');

const noBareText = {
  selector: 'JSXText[value=/\\S/]',
  message: 'User-visible strings come from src/shared/i18n/en.ts.',
};
const onlyThroughI18n = {
  group: ['**/i18n/en'],
  message: 'Read texts with useStrings() or useT(); `en` is only for shared/i18n.',
};
const noFeatureInShared = { group: ['@/features/*'], message: 'shared must not import a feature.' };
const noFixedFontScale = {
  selector: "JSXAttribute[name.name='allowFontScaling'][value.expression.value=false]",
  message: 'Never disable font scaling.',
};

module.exports = defineConfig([
  expo,
  { ignores: ['dist/*', 'src/shared/api/generated/*'] },
  {
    files: ['src/shared/**/*.{ts,tsx}'],
    rules: {
      'no-restricted-imports': [
        'error',
        { patterns: [noFeatureInShared, onlyThroughI18n] },
      ],
    },
  },
  {
    files: ['src/features/**/*.{ts,tsx}', 'app/**/*.{ts,tsx}'],
    rules: {
      'no-restricted-imports': [
        'error',
        { patterns: [{ group: ['@/features/*/*'], message: 'Import a feature through its index.ts only.' }, onlyThroughI18n] },
      ],
      'no-restricted-syntax': ['error', noBareText, noFixedFontScale],
    },
  },
  {
    // The schemas hold the English message that useValidationMessage looks up, and the i18n folder holds the texts themselves.
    files: ['src/shared/validation/**/*.{ts,tsx}', 'src/shared/i18n/**/*.{ts,tsx}'],
    rules: { 'no-restricted-imports': ['error', { patterns: [noFeatureInShared] }] },
  },
  {
    // Tests read the English texts to compare with what a screen shows.
    files: ['test/**/*.{ts,tsx}', '**/*.test.{ts,tsx}', '**/*.steps.{ts,tsx}'],
    rules: { 'no-restricted-imports': 'off' },
  },
]);
