# The Premisave platform on Coolify

This guide was written by tool/deploy_sync.py in the premisave-ai-service repository. Run it again after a service gains settings.

One Coolify resource that runs **8 services plus MongoDB, Redis and RabbitMQ**, already connected to each other. Nothing is built on the Coolify server: every service is the image its own repository publishes to `ghcr.io`.

| Service | Compose name | Port | Image |
|---|---|---|---|
| Auth | `auth` | 8080 | `ghcr.io/peacemakerbill/premisave_auth_service` |
| Messenger | `messenger` | 8081 | `ghcr.io/peacemakerbill/premisave-messenger-service` |
| Listing | `listing` | 8082 | `ghcr.io/peacemakerbill/premisave-listing-service` |
| Wallet | `wallet` | 8084 | `ghcr.io/peacemakerbill/premisave-wallet-service` |
| Property management | `property` | 8085 | `ghcr.io/peacemakerbill/premisave-property-management-service` |
| C2B Hakikisha | `c2b` | 8090 | `ghcr.io/peacemakerbill/premisave-c2b-hakikisha-service-m-pesa` |
| Developer | `developer` | 8091 | `ghcr.io/peacemakerbill/premisave-developer-service` |
| AI | `ai` | 8092 | `ghcr.io/peacemakerbill/premisave-ai-service` |

## Before the first deploy

1. **Publish the images.** Each repository has `.github/workflows/docker-image.yml`. Push `main` in every repository once, and open each Actions run to see it go green. That creates the `production` tag. (Until a repository has run once, its image does not exist and the deploy fails on pulling it.)
2. **Let the server pull them.** If a repository is private its image is private too. Either make the package public (GitHub, your profile, Packages, the package, Package settings, Change visibility), or sign the Coolify server in: SSH to it and run `docker login ghcr.io -u peacemakerbill` with a personal access token that has `read:packages`.
3. **Know five values.** The address of the web app (`FRONTEND_URL`), the Gmail address and its App Password (`MAIL_USERNAME`, `MAIL_PASSWORD`), and the Cloudinary name, key and secret. See `.env.example`.

## Deploy

1. Coolify, Project, Environment, **New Resource**, **Public Repository** (or Private with your GitHub App): `https://github.com/peacemakerbill/premisave-ai-service`.
2. Build Pack **Docker Compose**. Base Directory `/deploy/platform`. Docker Compose Location `/docker-compose.yml`.
   (Or New Resource, **Docker Compose Empty**, and paste `docker-compose.yml`. A pasted file does not follow Git, so paste again after a change.)
3. Under **Environment Variables** fill the values from `.env.example`. Coolify has already made up the secrets (they show as generated) and keeps them across deploys.
4. Under **Domains** give each service its address, with its port, for example `https://auth.example.com:8080`, `https://api-wallet.example.com:8084`. Services that need no public address (`property`, `c2b`) can keep the generated one or be left alone.
5. **Deploy.** The first start takes a few minutes: the images are large and every Java service waits for MongoDB.

## How the services are wired

- **Addresses.** Services call each other by name on the private network (`http://auth:8080`, `http://wallet:8084`, ...). Public addresses are only for browsers, the app and the providers.
- **One secret, many services.** `JWT_SECRET` is one generated value used by all of them, so a token from auth is accepted everywhere. The shared internal key (`INTERNAL_API_KEY`, `API_KEY`, `INTERNAL_SERVICE_API_KEY`) is one generated value too. The developer service has its own signing key, `API_KEY_PEPPER` and internal key, and the wallet is given the developer service's internal key.
- **Databases.** One MongoDB with a database per service (`premisave-auth`, `premisave-wallet`, ...), one Redis, one RabbitMQ (property). To use MongoDB Atlas for a service, set its `<NAME>_MONGODB_URI` variable (for example `WALLET_MONGODB_URI`).
- **Callbacks.** The wallet's M-Pesa and provider callback addresses default to the wallet's public address (`/payments/mpesa/b2c/result`, `/payments/stk-callback`, ...). Safaricom must be able to reach them over HTTPS, so give the wallet a real domain first and register those paths in the Daraja portal.
- **Developer events.** `COMMERCIAL_EVENTS_DISPATCHER_ENABLED` is `false`: the developer service cannot receive wallet events yet.
- **Variables that two services both read** get the service as a prefix (`LISTING_STORAGE_MODE`, `WALLET_STORAGE_MODE`, ...). A variable only one service reads keeps its own name.

## Not included

- **LiveKit** (voice and video calls). Use LiveKit Cloud, or the compose in the messenger repository's `deploy/livekit` on a server of its own, and set `LIVEKIT_URL`, `LIVEKIT_API_URL`, `LIVEKIT_API_KEY` and `LIVEKIT_API_SECRET`. Leaving them empty keeps calls off.
- **The Flutter web app.** Host it anywhere (Coolify static site, Cloudflare Pages, Netlify) and set `FRONTEND_URL` to its address.

## Updating

Push to `main` in a repository, wait for its image to publish, then **Redeploy** the resource in Coolify. To pin a version instead of `production`, set `PREMISAVE_TAG`.

## Checking

Open each public address with its health path: auth `/health`, messenger `/actuator/health`, listing, wallet and property `/system/health`, AI `/actuator/health`. C2B and the developer service have no health path; any answer (even 401 or 404) means the server is up.

The compose file was checked for syntax here, and every service's settings were checked against its `application.yml`, but nothing was deployed. Expect to adjust on the first real run.
