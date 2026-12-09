FROM --platform=$BUILDPLATFORM node:22-slim AS builder
WORKDIR /app/frontend

ENV PNPM_CONFIG_STRICT_DEP_BUILDS=false

RUN corepack enable && corepack prepare pnpm@11.7.0 --activate

COPY frontend/package.json frontend/pnpm-lock.yaml frontend/pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile

# Copy only files needed to build the app and avoid host artifacts like node_modules.
COPY frontend/components.json ./components.json
COPY frontend/prettier.config.js ./prettier.config.js
COPY frontend/eslint.config.js ./eslint.config.js
COPY frontend/tsconfig.json ./tsconfig.json
COPY frontend/vite.config.ts ./vite.config.ts
COPY frontend/public ./public
COPY frontend/src ./src
RUN pnpm build

FROM node:22-slim AS runtime

WORKDIR /app/frontend

ENV PNPM_CONFIG_STRICT_DEP_BUILDS=false

# Vite's SSR build externalizes npm dependencies instead of bundling them, so
# `dist/server/server.js` still does plain `require`/`import` of packages
# like react at runtime — node_modules must be present in the image.
# Use the same workspace-root layout as the builder stage so pnpm resolves
# the workspace correctly, and install production deps only.
RUN corepack enable && corepack prepare pnpm@11.7.0 --activate

COPY frontend/package.json frontend/pnpm-lock.yaml frontend/pnpm-workspace.yaml ./
# Runtime only ever runs `node dist/server/server.js` — strip npm/corepack/npx, the
# corepack-downloaded pnpm tarballs, and the pnpm store in the SAME RUN as the install,
# not a later one. pnpm's store is a global content-addressable cache populated from the
# whole lockfile graph (not just the --prod subset actually linked into node_modules), so
# even a --prod install leaves devDependency package contents — e.g. happy-dom's bundled
# self-signed test TLS cert/key, fixture data, not a real secret — sitting in the store.
# A separate later `RUN rm -rf` only hides that from the final merged filesystem; the
# layer that added it is still shipped in the image and its content stays extractable
# from that layer's history. One RUN means Docker only ever commits the net result, so
# the store's content is never captured in any shipped layer, closing both the CVE
# surface (its own goal) and this Trivy secret-scan finding it didn't actually prevent.
RUN pnpm install --frozen-lockfile --prod --ignore-scripts \
    && rm -rf /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/corepack \
    /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack \
    /usr/local/bin/pnpm /usr/local/bin/pnpx /usr/local/bin/yarn /usr/local/bin/yarnpkg \
    /root/.cache/node/corepack /root/.cache/pnpm /root/.local/share/pnpm /root/.npm \
    /home/node/.cache/node/corepack /home/node/.local/share/pnpm

# --only-upgrade libpcre2-8-0 pulls the Debian 12 security-repo fix (CVE-2026-86145,
# CVE-2026-89161) for whatever's already on the base image, without a general
# `apt-get upgrade -y` pulling in unrelated package churn. perl-base likewise
# (CVE-2026-13221, CVE-2026-8376 and others fixed in 5.36.0-7+deb12u4).
# The libpam packages get CVE-2025-6020 (fixed in 1.5.2-6+deb12u3).
# libzstd1 (CVE-2026-124851) and zlib1g (CVE-2026-85091) get the deb12u1 fixes.
# libc6 and libc-bin get CVE-2026-136270 (fixed in 2.36-9+deb12u15).
# The util-linux packages get CVE-2026-53613 (fixed in 2.38.1-5+deb12u4).
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && apt-get install -y --only-upgrade libpcre2-8-0 perl-base \
    libpam-modules libpam-modules-bin libpam-runtime libpam0g libzstd1 zlib1g \
    libc6 libc-bin bsdutils libblkid1 libmount1 libsmartcols1 libuuid1 mount util-linux \
    && rm -rf /var/lib/apt/lists/*

COPY --from=builder --chown=node:node /app/frontend/dist ./dist
COPY --chown=node:node frontend/server.mjs ./server.mjs

USER node
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=3s --start-period=15s --retries=3 CMD curl -f http://localhost:3000/healthz || exit 1
CMD ["node", "server.mjs"]