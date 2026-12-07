# docker/demo

The demo overlay and its invented firm, for the docs' screenshots.

- **The demo overlay.** `docker/demo/compose.demo.yaml` sets `HEALDAN_DEMO_FIXTURE=true`, and the `demo-fixture` seed fills a fresh stack with the invented firm in `docker/demo/manifest.json`, for the docs' screenshots (the Developer Guide's "A Demo Firm for Screenshots"). It refuses a repository with documents or with users besides `admin` and `_system`, and the overlay names its project `healdan-demo` (keep `-p` in the command anyway). Its users sign in with `Demo-Firm-2026`. After changing a source in `docker/demo/sources/`, rebuild with `python3 docker/demo/build.py` and commit the files with it. `DemoFixtureSeedTest` runs the real manifest.
