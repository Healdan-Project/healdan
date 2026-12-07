# clients/libreoffice

The LibreOffice extension's images, notices and version. `clients/CLAUDE.md` still applies.

- The extension's toolbar and menu images are in `clients/libreoffice/healdan/icons/`, rendered from the helper's icons and mark by `clients/helper/tools/IconRender` (outside the solution, so CI doesn't build it; run it by hand on a Mac after an icon changes, and commit the output). The package's own `THIRD-PARTY-NOTICES.txt` carries Tabler's licence. Bump `description.xml`'s version when the extension's content changes: the helper installs only a newer one over an installed copy.
