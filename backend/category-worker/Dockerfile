FROM node:24-alpine
WORKDIR /app
COPY package.json ./
COPY src ./src
COPY scripts ./scripts
RUN mkdir /data && chown node /data
USER node
ENV DB_PATH=/data/categories.db PORT=8080
EXPOSE 8080
CMD ["node", "src/node/server.js"]
