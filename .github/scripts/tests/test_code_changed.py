# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

"""Runs code-changed.sh on a throwaway git repository and checks what it tells the CI workflows."""

import os
import pathlib
import subprocess
import tempfile
import unittest

import _scripts

SCRIPT = _scripts.SCRIPTS / "code-changed.sh"


class CodeChangedTest(unittest.TestCase):

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.repo = pathlib.Path(self._tmp.name)
        self.git("init", "-q")
        self.write("README.md", "base\n")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "base")

    def tearDown(self):
        self._tmp.cleanup()

    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=Test", "-c", "user.email=test@example.org",
                        "-c", "commit.gpgsign=false", *args], cwd=self.repo, check=True, capture_output=True)

    def write(self, name, text):
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def change(self, *names):
        """Commits the named files on top of the base commit, as a pull request's merge commit would."""
        for name in names:
            self.write(name, f"changed {name}\n")
        self.git("add", "-A")
        self.git("commit", "-q", "-m", "change")

    def code(self, event="pull_request"):
        output = self.repo / "github-output"
        output.write_text("", encoding="utf-8")
        env = dict(os.environ, GITHUB_EVENT_NAME=event, GITHUB_OUTPUT=str(output))
        subprocess.run(["bash", str(SCRIPT)], cwd=self.repo, env=env, check=True, capture_output=True)
        return output.read_text(encoding="utf-8").strip()

    def outputs(self, event="pull_request"):
        """The code and clients outputs; the web output has its own tests."""
        return [line for line in self.code(event).splitlines() if not line.startswith("web=")]

    def web(self, event="pull_request"):
        return next(line for line in self.code(event).splitlines() if line.startswith("web="))

    def test_site_only_is_docs(self):
        self.change("site/hugo.yaml", "site/static/favicon.svg")
        self.assertEqual(["code=false", "clients=false"], self.outputs())

    def test_site_and_java_is_code(self):
        self.change("site/hugo.yaml", "healdan-core/src/main/java/A.java")
        self.assertEqual(["code=true", "clients=false"], self.outputs())

    def test_docs_only_still_docs(self):
        self.change("docs/x.md")
        self.assertEqual(["code=false", "clients=false"], self.outputs())

    def test_markdown_under_src_is_code(self):
        self.change("logicaldoc-core/src/test/resources/README.md")
        self.assertEqual(["code=true", "clients=false"], self.outputs())

    def test_push_is_code(self):
        self.change("site/hugo.yaml")
        self.assertEqual(["code=true", "clients=true"], self.outputs(event="push"))

    def test_clients_only_is_not_code(self):
        self.change("clients/helper/x.cs", "clients/libreoffice/src/y.py")
        self.assertEqual(["code=false", "clients=true"], self.outputs())

    def test_clients_and_java_is_both(self):
        self.change("clients/helper/x.cs", "healdan-core/src/main/java/A.java")
        self.assertEqual(["code=true", "clients=true"], self.outputs())

    def test_java_only_is_not_clients(self):
        self.change("healdan-core/src/main/java/A.java")
        self.assertEqual(["code=true", "clients=false"], self.outputs())

    def test_push_is_both(self):
        self.change("clients/helper/x.cs")
        self.assertEqual(["code=true", "clients=true"], self.outputs(event="push"))

    def test_the_api_contract_runs_the_clients(self):
        # The helper's ContractTests read openapi.yaml, so a server change to it must run them (final review I3).
        self.change("healdan-api/src/main/resources/healdan/api/openapi.yaml")
        self.assertEqual(["code=true", "clients=true"], self.outputs())

    def test_the_web_apps_tokens_run_the_clients(self):
        # The helper's TokensTests read tokens.css, so a web change to it must run them (#383)
        self.change("healdan-web/web/packages/ui/src/tokens.css")
        self.assertEqual(["code=true", "clients=true"], self.outputs())
        self.assertEqual("web=true", self.web())
        self.change("healdan-web/web/packages/ui/src/icons.module.css")
        self.assertEqual(["code=true", "clients=false"], self.outputs())

    def test_other_api_files_dont_run_the_clients(self):
        self.change("healdan-api/src/main/java/com/logicaldoc/healdan/api/ApiServlet.java",
                    "healdan-api/src/main/resources/healdan/api/other.yaml")
        self.assertEqual(["code=true", "clients=false"], self.outputs())

    def test_addin_runs_the_build_and_the_clients(self):
        # healdan-api packages clients/office/ into its jar and serves it, so a change there builds the server as well
        self.change("clients/office/web/taskpane.html")
        self.assertEqual(["code=true", "clients=true"], self.outputs())
        self.change("clients/office/manifest.template.xml", "clients/helper/x.cs")
        self.assertEqual(["code=true", "clients=true"], self.outputs())

    def test_addin_docs_are_still_docs(self):
        self.change("clients/office/README.md")
        self.assertEqual(["code=false", "clients=true"], self.outputs())

    def test_clients_and_docs_is_not_code(self):
        self.change("clients/helper/x.cs", "docs/x.md")
        self.assertEqual(["code=false", "clients=true"], self.outputs())

    def test_the_web_app_is_code_and_web(self):
        self.change("healdan-web/web/package.json")
        self.assertEqual(["code=true", "clients=false"], self.outputs())
        self.assertEqual("web=true", self.web())

    def test_the_api_contract_runs_the_web_app(self):
        self.change("healdan-api/src/main/resources/healdan/api/openapi.yaml")
        self.assertEqual("web=true", self.web())

    def test_the_admin_contract_runs_the_web_app_only(self):
        # The Admin app's types are generated from openapi-admin.yaml; the helper's contract tests don't read it
        self.change("healdan-api/src/main/resources/healdan/api/openapi-admin.yaml")
        self.assertEqual(["code=true", "clients=false"], self.outputs())
        self.assertEqual("web=true", self.web())

    def test_the_web_workflow_runs_the_web_app(self):
        self.change(".github/workflows/web.yml")
        self.assertEqual("web=true", self.web())

    def test_the_file_kinds_run_the_web_app(self):
        # @healdan/ui's kindIcons.test.ts and scripts/file-kinds.test.mjs read the server's kinds of file
        for path in ("healdan-core/src/main/java/com/logicaldoc/healdan/listing/FileKinds.java",
                     "healdan-core/src/main/java/com/logicaldoc/healdan/HealdanConstants.java"):
            self.change(path)
            self.assertEqual("web=true", self.web(), path)

    def test_docs_and_other_code_are_not_web(self):
        self.change("site/content/x.md")
        self.assertEqual("web=false", self.web())
        self.change("healdan-core/src/main/java/A.java")
        self.assertEqual("web=false", self.web())

    def test_web_docs_are_not_web(self):
        # healdan-web/CLAUDE.md is guidance for Claude Code, not the apps
        self.change("healdan-web/CLAUDE.md")
        self.assertEqual(["code=false", "clients=false"], self.outputs())
        self.assertEqual("web=false", self.web())
        self.change("healdan-web/CLAUDE.md", "healdan-web/web/package.json")
        self.assertEqual("web=true", self.web())

    def test_web_markdown_under_src_is_web(self):
        # As for code: Markdown under src/ can be something the apps or their tests read
        self.change("healdan-web/web/apps/user/src/x.md")
        self.assertEqual("web=true", self.web())

    def test_push_is_web(self):
        self.change("site/content/x.md")
        self.assertEqual("web=true", self.web(event="push"))


if __name__ == "__main__":
    unittest.main()
