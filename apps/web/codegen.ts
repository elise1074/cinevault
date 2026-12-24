import type { CodegenConfig } from '@graphql-codegen/cli';

const config: CodegenConfig = {
  schema: '../../contracts/graphql/schema.graphqls',
  documents: ['src/lib/api/documents.ts'],
  generates: {
    'src/lib/api/generated/graphql.ts': {
      plugins: ['typescript', 'typescript-operations'],
      config: {
        useTypeImports: true,
        enumsAsTypes: true,
      },
    },
  },
};

export default config;
