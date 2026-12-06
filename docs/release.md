# Release

How a version of the connector reaches Maven Central (`com.tenavu:tenavu-logger-connector`), and what
the repository owner sets up once. Nothing here publishes by itself: both workflows are off until the
repository variables below are `true`.

## The flow

1. Commits to `main` follow Conventional Commits. `main` keeps the next version as `X.Y.Z-SNAPSHOT`
   in `pom.xml`; nobody edits that version by hand.
2. [release-please](https://github.com/googleapis/release-please) (workflow `release-please.yml`, Maven
   strategy, no custom configuration beyond `release-please-config.json`) keeps one release pull
   request open: it removes `-SNAPSHOT` from the version of every `pom.xml` of the repository and writes
   `CHANGELOG.md`. A `Release-As: X.Y.Z` line as the last paragraph of a squash message forces a version.
3. On that pull request CI runs the build, the JUnit tests, `openspec` and `actionlint`, and, only there,
   the invoker applications of `src/it` (`integration / verify`).
4. Merging it makes release-please create the tag `vX.Y.Z` and the GitHub release, then open a pull
   request that returns `main` to the next `-SNAPSHOT`.
5. The tag starts `release.yml`:
   - `gate`: the tag equals the version of the pom, has no `-SNAPSHOT`, is on `main`, and the checks
     required on `main` are green on that very commit;
   - `integration`: the invoker applications again, on the tagged commit;
   - `publish`: in the environment `maven-central` (its reviewer approves), `mvn -Prelease deploy
     -DskipTests` signs and uploads to the Central Portal and waits until it is published; then it
     looks for the version on `repo.maven.apache.org`.

A version on Maven Central cannot be removed or replaced. A mistake is fixed by a new version.

Locally, nothing needs a credential: `mvn clean verify`, `-Punit` and `-Pintegration` are the tests;
`mvn clean verify -Prelease -Dgpg.skip -DskipTests` builds the files Central asks for (jar,
`mule-plugin` jar, sources, javadoc, pom) in `target/`. Do not run `deploy` locally.

## One-time setup (owner)

None of this is done by the pull request that adds the workflows.

1. **Namespace.** In the [Central Portal](https://central.sonatype.com), verify the namespace
   `com.tenavu` (a DNS TXT record on `tenavu.com`) and generate a user token.
2. **Signing key.** A key made for this project, its public part on `keys.openpgp.org`:
   ```bash
   gpg --full-generate-key
   gpg --armor --export-secret-keys <KEY ID>   # the value of GPG_PRIVATE_KEY
   gpg --keyserver keys.openpgp.org --send-keys <KEY ID>
   ```
3. **Release App.** A GitHub App installed on this repository alone, with Contents, Pull requests and
   Issues read and write and no webhook (its key goes to the password manager). A pull request or a tag
   made with `GITHUB_TOKEN` starts no workflow, so release-please needs it.
4. **Environments, secrets and variables.**
   ```bash
   gh api -X PUT repos/tenavu/tenavu-logger/environments/release-please
   gh variable set RELEASE_APP_CLIENT_ID --env release-please -R tenavu/tenavu-logger
   gh secret set RELEASE_APP_PRIVATE_KEY --env release-please -R tenavu/tenavu-logger < app-key.pem
   gh api -X PUT repos/tenavu/tenavu-logger/environments/maven-central \
     -F 'reviewers[][type]=User' -F 'reviewers[][id]=<owner user id>' \
     -f 'deployment_branch_policy[protected_branches]=false' -F 'deployment_branch_policy[custom_branch_policies]=true'
   gh api -X POST repos/tenavu/tenavu-logger/environments/maven-central/deployment-branch-policies -f name='v*' -f type=tag
   gh secret set CENTRAL_USERNAME --env maven-central -R tenavu/tenavu-logger
   gh secret set CENTRAL_PASSWORD --env maven-central -R tenavu/tenavu-logger
   gh secret set GPG_PRIVATE_KEY --env maven-central -R tenavu/tenavu-logger
   gh secret set GPG_PASSPHRASE --env maven-central -R tenavu/tenavu-logger
   ```
5. **Tag ruleset.** `v*` tags are created only by the release App (bypass) and cannot be deleted or
   moved.
6. **Switches**, only when everything above is done and the version is final:
   ```bash
   gh variable set RELEASE_PLEASE_ENABLED --body true -R tenavu/tenavu-logger
   gh variable set MAVEN_CENTRAL_PUBLISH --body true -R tenavu/tenavu-logger
   ```
   Without `MAVEN_CENTRAL_PUBLISH`, a tag runs the gate and the integration job and publishes nothing.
