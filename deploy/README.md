# Deploying the Premisave AI service

One Docker image runs everywhere. What makes an environment development, staging or production is only the environment variables.

| Environment | Branch | Image tag | Data |
|---|---|---|---|
| development | `develop` | `development` | throw-away, on your machine |
| staging | `staging` | `staging` | its own database, never production's |
| production | `main` | `production`, or a version such as `1.0.0` | managed MongoDB with backups |

`.github/workflows/docker-image.yml` builds the image on every pull request and publishes it to `ghcr.io/peacemakerbill/premisave-ai-service` when a branch or a version tag is pushed.

## Files

| File | What it is for |
|---|---|
| `Dockerfile`, `docker/entrypoint.sh` | The image. Builds with Maven, runs Java 21, listens on `PORT` (or 8092) |
| `docker-compose.yml` | Development: the service with its own MongoDB |
| `docker-compose.production.yml` | One server with Docker, pulling the published image (use the `staging` tag for staging) |
| `deploy/env/*.env.example` | The values each environment needs |
| `.github/workflows/docker-image.yml` | Builds the image and publishes it to ghcr.io |

## Try it with Docker Compose

```bash
cp .env.example .env
# put at least one API key in .env, or add it later in Admin
docker compose up --build
```

The console is at `http://localhost:8092/console` and the health check at `http://localhost:8092/actuator/health`.

## How it fits with the other services

The AI service has no sign in of its own. It checks the token a person already has and then calls the other services with that same token, so each environment is a set, and these values must agree:

| AI service | Other service | Rule |
|---|---|---|
| `JWT_SECRET` | auth-service `JWT_SECRET` | Identical, so an auth token is accepted here |
| `DEVELOPER_JWT_SECRET` | developer-service `DEVELOPER_JWT_SECRET` | Identical. Only needed for developer sign in |
| `AUTH_SERVICE_URL` and the others | their public addresses | Reachable from the AI service |
| `MONGODB_URI` | every other service | A database of its own, never shared |

Staging pairs with staging and production with production. Never point staging at a production service.

## What every environment needs

| Variable | Notes |
|---|---|
| `MONGODB_URI` | MongoDB Atlas address, or the bundled MongoDB in compose |
| `JWT_SECRET` | Has no safe default. Set the same value as the auth-service |
| `AI_ENCRYPTION_KEY` | Long and random. Keeps saved API keys unreadable in the database. Keep a copy: change it and every saved key has to be entered again |
| `*_SERVICE_URL` | Where the other services answer |
| `ANTHROPIC_API_KEY`, `DEEPSEEK_API_KEY`, `OPENAI_API_KEY` | At least one, here or in Admin |
| `CORS_ALLOWED_ORIGINS` | The address of the web app. `*` only while testing |

## Platform notes

- **MongoDB:** Render, Heroku and Fly.io have none. Use MongoDB Atlas.
- **Port:** the entrypoint copies the platform's `PORT` into `SERVER_PORT`.
- **Several copies:** chats, runs and saved settings live in MongoDB, so the service can run as several copies behind a load balancer. Two things are per copy: the rate limiter, so a person may get a slightly higher limit than set, and a short settings cache, so a change made in Admin reaches every copy within a few seconds.
- **Long answers:** a request that asks the model several times can take a minute. Set the platform's request timeout to at least 120 seconds. The app does not wait: it sends the message and then follows the run.
- **Secrets:** put `JWT_SECRET`, `AI_ENCRYPTION_KEY` and the API keys in the platform's secret store, not in the repository.
- The image and the compose files were checked for syntax but not built on a hosting platform. The first GitHub Actions run is the first real build.
