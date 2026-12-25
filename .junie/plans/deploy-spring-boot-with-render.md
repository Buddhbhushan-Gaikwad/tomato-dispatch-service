---
sessionId: session-261223-152041-hhxt
---

# Requirements

### Goal
Publish a simple public website at a GitHub Pages-style URL and run the Tomato Spring Boot API as a Dockerized Railway service connected to Neon PostgreSQL and Upstash Redis. Keep production credentials in Railway’s private variables, not in GitHub or the image.

### URLs and deployment workflow
- The Pages website URL will look like `https://<github-username>.github.io/<repository-name>/`.
- The API will have a separate Railway-provided HTTPS URL; Swagger will be available at `https://<railway-domain>/docs`. Railway’s generated domain is not guaranteed to contain the repository name.
- GitHub Pages can host static frontend files, but it cannot run this Java backend or securely store backend credentials. The frontend and API are separate deployables.
- After deployment, edit a feature locally, run tests, and push to the connected GitHub branch. Railway rebuilds and redeploys the Docker image; GitHub Pages republishes frontend changes. Existing service URLs remain the same through ordinary redeploys.
- If a release breaks production, inspect Railway deployment logs and roll back to the last working deployment, then fix and push a new change. Database changes must use Flyway migrations; new secrets belong in Railway Variables.

### Scope and safety
- In scope: Dockerize and deploy the API, publish a small static Pages entry site linked to the API documentation, configure the site to call the API safely, and document the repeatable feature-release and recovery workflow.
- Out of scope: a complete customer ordering, rider, restaurant, or admin web application; those user-facing workflows need separate product requirements.
- Keep Neon, Upstash, Gemini, JWT, and webhook secrets out of Git commits and Docker images. `.env.example` should contain placeholders only. Rotate any credentials that were real and previously exposed.

# Technical Design

### Current Implementation
- The repository is a Java 21 / Spring Boot 4.2.1 Maven backend (`pom.xml`) with REST controllers and Swagger at `/docs`; there are no frontend assets, Dockerfile, or deployment workflows yet.
- `src/main/resources/application.yaml` listens on `SERVER_PORT` and configures Redis via host and port. `RiderLocationService` uses `StringRedisTemplate`; configure Spring Data Redis with the Upstash `rediss://` URL without changing the service.
- Flyway uses `src/main/resources/db/migration/V1__create_initial_schema.sql`, and Hibernate validates mappings. `TOMATO_DB_*`, `TOMATO_JWT_*`, and `TOMATO_GEMINI_API_KEY` are already application configuration inputs.
- `SecurityConfig` defines the secured REST endpoints but no CORS policy; browser requests from the Pages origin need an explicit allowed origin. The `.env` file is ignored and `.env.example` must remain placeholder-only.

### Key Decisions
- Use a GitHub-connected Railway service that builds the repository’s root `Dockerfile`; Railway can redeploy on pushes to the selected branch. Use Docker Desktop for local image testing; a separate container registry or custom GitHub Actions pipeline is not required for the API.
- Publish the static entry site from a dedicated frontend directory to GitHub Pages. Keep it separate from the Java API, and set its API base URL to the generated Railway domain.
- Configure `SecurityConfig` to allow only the exact GitHub Pages origin for browser API calls. Do not use a permissive wildcard CORS policy.
- Pass Upstash’s TLS `rediss://` connection string through Railway Variables. Keep Neon’s JDBC URL, username, and password as separate Railway variables.
- Let Flyway apply V1 to a new empty Neon database. For an existing schema, back up and verify it before any one-time baseline; do not enable automatic baselining permanently.

### Proposed Changes
- Add a Java 21 root `Dockerfile` and `.dockerignore`; build the packaged app with the Maven wrapper and exclude `.env`, `target`, `.git`, and IDE files from the image context.
- Update `src/main/resources/application.yaml` to listen on Railway’s injected `PORT` with a local fallback and accept `TOMATO_REDIS_URL` (local `redis://` default; production Upstash `rediss://`).
- Configure the Pages frontend’s API base URL and add an exact-origin CORS rule in `src/main/java/com/tomato/config/SecurityConfig.java`.
- Add a minimal static entry page and a GitHub Pages publish workflow; link to the Railway API docs. Keep backend secrets only in Railway Variables.

### Production Variables and URL examples
- Railway Variables: Neon `TOMATO_DB_URL` (TLS-enabled JDBC URL), `TOMATO_DB_USERNAME`, and `TOMATO_DB_PASSWORD`; Upstash `TOMATO_REDIS_URL` (`rediss://`, not an Upstash REST URL/token); a newly generated strong `TOMATO_JWT_SECRET`; and `TOMATO_JWT_ISSUER` set to the exact Railway API base URL.
- Set `TOMATO_AI_PROVIDER=gemini` and `TOMATO_GEMINI_API_KEY` only when enabling Gemini support. Keep `TOMATO_EVAL_ACTORS_ENABLED=false`; add the payment webhook secret only when production webhooks are configured.
- Example Pages site: `https://<github-username>.github.io/<repository-name>/`.
- Example Railway API and docs: `https://<railway-domain>/` and `https://<railway-domain>/docs`.
- Local Docker docs: `http://localhost:8080/docs` (local machine only). GitHub Pages alone cannot provide a public Spring Boot API.

# Testing and Operations

### Validation Approach
- Run the Maven tests, build and start the Docker image locally with private local variables, and verify `/docs` before deployment.
- After deployment, confirm Railway logs show Flyway and Hibernate startup success; check API access, Neon/Upstash connections, and Pages-to-API browser requests.
- On a failed release, inspect Railway logs and redeploy the last known-good deployment before publishing the fix.

### Key Scenarios
- A fresh Neon database receives Flyway V1, then Hibernate schema validation succeeds.
- Upstash Redis connects over TLS, and the Pages origin can call the API while other browser origins remain disallowed.
- Login/token creation uses the configured production JWT secret and issuer; Gemini support works only when its key is configured.
- Pushing a backend change rebuilds/redeploys the Railway container; pushing a frontend change republishes GitHub Pages. The public URLs remain stable across normal updates.
- A feature requiring schema changes includes a new versioned Flyway migration; a new credential is added in Railway Variables and is not committed.

# Delivery Steps

### * Step 1: Make the Spring Boot API Railway-ready
The API builds into a safe Java 21 Docker image and accepts Railway’s runtime port and Upstash TLS URL.

- Add a root `Dockerfile` and `.dockerignore`; build with the Maven wrapper and keep local secrets out of the image.
- Update `src/main/resources/application.yaml` for Railway `PORT` with the current local port as fallback and support `TOMATO_REDIS_URL`.
- Keep `.env.example` placeholders safe and rotate any values that were real and previously exposed.
- Run Maven tests and build/run the image locally with Docker Desktop.

###   Step 2: Deploy the API on Railway
Railway builds the container from the GitHub repository and exposes the API at a generated HTTPS domain.

- Connect the repository and deployment branch to Railway; configure the service to build the root `Dockerfile` and generate a public domain.
- Add Neon, Upstash TLS Redis, JWT, and optional Gemini values in Railway Variables, never in the repository or image.
- Set `TOMATO_JWT_ISSUER` to the exact Railway API base URL; allow Flyway V1 to run only on a fresh empty Neon database.
- Check Railway logs and verify the API docs at `https://<railway-domain>/docs`.

###   Step 3: Publish the Pages site and connect it to the API
The GitHub Pages URL serves a static entry page that points to and can call the deployed Railway API.

- Add a minimal static site in a dedicated frontend directory and configure a GitHub Pages workflow to publish it.
- Set its API base URL to the Railway public domain; configure `SecurityConfig` to allow only the exact Pages origin.
- Verify the Pages URL format `https://<github-username>.github.io/<repository-name>/` and test a browser request to a safe public API endpoint.

###   Step 4: Document feature releases and production recovery
The README explains how to release a feature through GitHub and recover safely if a deployment fails.

- Document the routine: implement locally, run tests and Docker smoke checks, commit and push to the connected branch, then verify the Railway deployment and Pages publish.
- Explain that backend changes produce a new Docker build on Railway, frontend changes update GitHub Pages, and normal deployments keep the existing URLs.
- Document operational changes: add secrets in Railway Variables, use versioned Flyway migrations for schema changes, inspect Railway logs when something fails, and roll back to the last working deployment before releasing a fix.