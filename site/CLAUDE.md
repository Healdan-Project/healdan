# site

The docs site's source. The rule that docs change in the same PR as the code they describe is in the root `CLAUDE.md`.

- `site/` is the source of https://docs.healdan.com. It's Hugo 0.168.0 (the standard edition) with the Hextra theme vendored in `site/_vendor/`, so building needs neither Go nor the network. Preview with `hugo server --source site`. The design is `docs/superpowers/specs/2026-10-23-docs-site-design.md`.
- Each manual is a top-level folder (`install/`, `user/`, `admin/`, `developer/`) with `cascade: { type: docs }`, and the left nav shows only the current one. `site/layouts/_partials/sidebar.html` overrides Hextra's for the phone menu, with each change marked `Healdan:`; re-apply them when upgrading Hextra.
- The writing rules are on the Developer Guide's Writing Docs page (`site/content/developer/writing-docs.md`): Title Case for titles, headings and labels, British spelling, Healdan's glossary terms.
  - Quote a front-matter value containing ` #`, and end a heading that ends in `#` with `\#`. YAML and Markdown drop them otherwise.
- The `Docs site` check (`.github/workflows/docs-site.yml`) runs `python3 -m unittest discover -s .github/scripts/tests`, a strict build (`--panicOnWarning`), `check-site-sources.py` and `check-site-links.py`. It publishes to GitHub Pages from `master` only while the repository variable `DOCS_PUBLISH` is `true`.
