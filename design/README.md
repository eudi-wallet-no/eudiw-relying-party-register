# design

This directory is the only owner of the Designsystemet version and theme in the
monorepo. The build writes the generated style files into each application that
has a user interface.

## Prerequisites

- Node.js 22.12.0 or later
- npm

## Content

| Path                       | Content                                                                  |
|----------------------------|--------------------------------------------------------------------------|
| `package.json`             | The Designsystemet version. Both `@digdir` packages must have one version. |
| `designsystemet.config.json` | The `digdir` theme and the output directories.                          |
| `scripts/build.mjs`        | Copies the component styles and the license into the applications.       |

## Output

The build writes the same three files to these directories:

- `apps/eudiw-rp-register-admin/src/main/resources/static/designsystemet/`
- `apps/eudiw-rp-register-lookup-web/src/main/resources/static/designsystemet/`

| File             | Content                                                     |
|------------------|-------------------------------------------------------------|
| `components.css` | The component styles from `@digdir/designsystemet-css`.      |
| `digdir.css`     | The theme that the Designsystemet tool builds from the config. |
| `LICENSE`        | The license of the component styles.                         |

Commit the generated files. Each application gets the files inside its own
directory, because the Docker build copies only `apps/<app>`. The fragment
`templates/fragments/general.html` in each application links the files.

Do not edit the generated files. Put application-specific CSS in the
application `static/css/styles.css` file.

## Build

```bash
cd design
npm ci
npm run build
```

The build is idempotent. A second run gives the same result.

Run the build on a local machine, and commit the generated files when the
Designsystemet version or the theme changes. No pipeline runs the build, and no
pipeline compares the committed files with the configuration.

## Upgrade Designsystemet

1. Set one new version for `@digdir/designsystemet` and
   `@digdir/designsystemet-css` in `package.json`. Dependabot can open this pull
   request.
2. Run `npm ci && npm run build`.
3. Read `git diff`. The diff must contain one change for each application.
4. Compare the `ds-` classes in the application templates with the new
   `components.css`. This step finds a class that the new version removed or
   renamed.
5. Commit the result. The application pipelines test the applications. They do
   not compare the committed files with the configuration.

### Interval

Do not upgrade for each release. Upgrade each quarter, or immediately when a
release contains an accessibility fix or a security fix.

### Points that need a visual check

- The earlier theme used values such as `letter-spacing: 0.5%`. A browser
  ignores a percentage for `letter-spacing`. The new theme uses `0.005em`,
  which a browser applies. The values are less than one pixel, so the change is
  small. Check the text in forms, tables and alerts.
- Version 1.24.1 moves the high-contrast rules. The theme now maps its tokens
  to system colours in a `forced-colors` layer, and the component styles use
  `forced-color-adjust`. Check the interface in a high-contrast mode.

## Theme

The `digdir` theme in `designsystemet.config.json` agrees with the
issuer-ui-demo theme in the bevisporten repository. Change the file here, not
in an application.
