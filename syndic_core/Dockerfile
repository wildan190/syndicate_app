FROM elixir:1.17-alpine

RUN apk add --no-cache build-base git postgresql-client bash inotify-tools

WORKDIR /app

ENV MIX_ENV=dev

RUN mix local.hex --force && \
    mix local.rebar --force

COPY mix.exs ./
RUN mix deps.get

COPY . .

RUN chmod +x /app/entrypoint.sh

EXPOSE 4000

ENTRYPOINT ["/app/entrypoint.sh"]
