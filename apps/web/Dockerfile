# syntax=docker/dockerfile:1.7
FROM node:22-alpine AS build
RUN corepack enable && corepack prepare pnpm@10.34.10 --activate
WORKDIR /workspace/apps/web
COPY contracts/graphql/schema.graphqls /workspace/contracts/graphql/schema.graphqls
COPY apps/web/package.json apps/web/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY apps/web ./
RUN pnpm codegen && pnpm build

FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production
ENV PORT=3000
COPY --from=build /workspace/apps/web/build ./build
COPY --from=build /workspace/apps/web/package.json ./package.json
EXPOSE 3000
CMD ["node", "build"]
