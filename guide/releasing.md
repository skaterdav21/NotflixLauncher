[← Back to the README](../README.md)

# Releasing (maintainers)

## Releasing

Releases are built by the **Release** workflow (Actions tab → Release → Run workflow): pick the branch, type the version (higher than the last release, `1.2.4-beta.6` for a beta) and tick **Pre-release** for the Beta update channel. It signs the APKs and publishes them as a GitHub release; the in-app updater reads this repo's releases.

It needs these repository secrets: `NUVIO_RELEASE_KEYSTORE_BASE64`, `NUVIO_RELEASE_KEY_ALIAS`, `NUVIO_RELEASE_KEY_PASSWORD`, `NUVIO_RELEASE_STORE_PASSWORD` (or the `LAUNCHER_*` equivalents), and `TMDB_API_KEY` for artwork and logos, plus `NUVIO_BACKEND_URL` / `NUVIO_BACKEND_KEY` for the Nuvio account. Without `TMDB_API_KEY` the app shows titles as plain text instead of logos.

**Branches.** `dev` is the release branch: it holds what is shipped, and stable releases are built from it (run the Release workflow on `dev` with **Pre-release** off and a plain version like `1.2.5`). A change is made on its own branch, and a beta is built from that branch (tick **Pre-release**, version like `1.2.5-beta.1`). When a beta has been tested, merge the branch into `dev`. Nothing is built from `main`. The workflow refuses a stable build from any branch but `dev`, a beta from `main`, and a version whose suffix doesn't match.
