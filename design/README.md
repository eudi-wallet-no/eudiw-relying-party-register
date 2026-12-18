# Designsystemet maintenance

This directory owns the Designsystemet version and the `digdir` theme for both UI
applications. Each application contains committed `components.css`, `digdir.css`,
and `LICENSE` files in `src/main/resources/static/designsystemet/`.

## Maintenance

For maintenance, Node.js 22.12.0 or later, npm, and npm registry access are necessary.
No pipeline runs this build or compares the committed CSS with its source files.

Change the shared theme in `designsystemet.config.json`. Put application-specific
CSS in `static/css/styles.css`. Do not edit the generated files directly.
The MIT copyright and permission notices accompany the component CSS.

### Rebuild

Use the locked versions after a theme change or to reproduce the output.
From the repository root, run:

```bash
cd design
npm ci
npm run build
```

The build writes the files to both applications. It does not select a newer
version, commit, or push. Complete [Verify and commit](#verify-and-commit).

### Upgrade

From the repository root, run:

```bash
cd design
npm run upgrade
```

The command queries the latest version tags for both packages. It installs the
same stable version, updates `package.json` and `package-lock.json`, and rebuilds
both applications' CSS. If the latest versions differ or are not stable, it stops
before installation. It does not commit or push.

Read the release notes. Complete [Verify and commit](#verify-and-commit).
Upgrade each quarter, or immediately for an accessibility fix or a security fix.

## Verify and commit

1. From the repository root, examine `git diff` for both applications.
2. Compare `ds-` classes in templates and JavaScript with `components.css`.
   Make sure the new version supports the markup.
3. Examine forms, tables, alerts, and loading indicators in both applications.
   Examine both interfaces in high-contrast mode.
4. Run the relevant application checks from each application's README.
5. Commit the source changes, lockfile, and output files together. Push the commit.
