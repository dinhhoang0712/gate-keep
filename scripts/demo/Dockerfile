# Gate-Keep demo dataset job (compose service `demo-seed`). Build context is the repository root; Dockerfile.dockerignore keeps it to the files below.
FROM node:22-bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends postgresql-client ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /demo
COPY scripts/demo/seed-demo.mjs /demo/seed-demo.mjs
COPY docs/design/batch-03/standard-dataset-v2/ticketing-roster.json docs/design/batch-03/standard-dataset-v2/ticketing-content.json /demo/data/
COPY docs/design/batch-03/standard-dataset-v2/assets/banners/ /demo/data/banners/
RUN mkdir -p /state && chown node:node /state
USER node
ENV DEMO_STATE_DIR=/state DEMO_DATA_DIR=/demo/data
CMD ["node", "/demo/seed-demo.mjs", "auto"]
