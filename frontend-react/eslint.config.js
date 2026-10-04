import js from '@eslint/js';
import reactHooks from 'eslint-plugin-react-hooks';
import reactRefresh from 'eslint-plugin-react-refresh';
import { defineConfig, globalIgnores } from 'eslint/config';
import globals from 'globals';
import tseslint from 'typescript-eslint';

export default defineConfig([
  // src/components/ui is shadcn's generated code and src/api/schema.d.ts is generated from api/openapi.yaml:
  // both are replaced by their generators, so neither is linted.
  globalIgnores(['dist', 'src/components/ui', 'src/api/schema.d.ts']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      js.configs.recommended,
      tseslint.configs.recommended,
      reactHooks.configs.flat.recommended,
      reactRefresh.configs.vite,
    ],
    rules: {
      // Pure helpers are kept beside the component that uses them, where their tests find them. The price is a
      // full reload instead of a hot update when one of those files is edited.
      'react-refresh/only-export-components': 'off',
    },
    languageOptions: { ecmaVersion: 2023, globals: globals.browser },
  },
]);
