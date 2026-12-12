# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

import contextlib
import io
import pathlib
import subprocess
import tempfile
import unittest

import _scripts

checker = _scripts.load("check-gui-imports")

GUI = "com.logicaldoc.gui.common.client.ServerException"
GWT = "com.google.gwt.user.server.rpc.RemoteServiceServlet"


class CheckGuiImportsTest(unittest.TestCase):

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.repo = pathlib.Path(self._tmp.name)
        subprocess.run(["git", "init", "-q"], cwd=self.repo, check=True)
        self._exempt = checker.EXEMPT
        checker.EXEMPT = {}

    def tearDown(self):
        checker.EXEMPT = self._exempt
        self._tmp.cleanup()

    def write(self, name, text, track=True):
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        if track:
            subprocess.run(["git", "add", name], cwd=self.repo, check=True)

    def problems(self):
        return checker.find_problems(self.repo)

    def test_gui_import_reported_with_file_and_line(self):
        self.write("healdan-core/src/main/java/A.java", f"package a;\n\nimport {GUI};\nclass A {{}}\n")
        self.assertEqual([f"healdan-core/src/main/java/A.java:3: imports {GUI}"], self.problems())

    def test_gwt_import_reported(self):
        self.write("healdan-storage/src/test/java/B.java", f"package b;\nimport {GWT};\n")
        self.assertEqual([f"healdan-storage/src/test/java/B.java:2: imports {GWT}"], self.problems())

    def test_static_and_wildcard_imports_reported(self):
        self.write("docker/tools/src/main/java/C.java",
                   "import static com.logicaldoc.gui.common.client.Session.get;\n"
                   "import com.google.gwt.core.client.*;\n")
        name = "docker/tools/src/main/java/C.java"
        self.assertEqual([f"{name}:1: imports com.logicaldoc.gui.common.client.Session.get",
                          f"{name}:2: imports com.google.gwt.core.client.*"], self.problems())

    def test_comments_and_strings_pass(self):
        self.write("healdan-core/src/main/java/D.java",
                   f"// import {GUI};\n/* see com.logicaldoc.gui */\n"
                   f"class D {{ String s = \"import {GWT};\"; }}\n/**\n * import {GUI};\n */\n")
        self.assertEqual([], self.problems())

    def test_other_imports_pass(self):
        self.write("healdan-core/src/main/java/E.java",
                   "import com.logicaldoc.core.document.Document;\nimport com.logicaldoc.guidance.X;\n"
                   "import com.google.gson.Gson;\n")
        self.assertEqual([], self.problems())

    def test_files_outside_healdan_modules_pass(self):
        self.write("logicaldoc-webapp/src/main/java/F.java", f"import {GUI};\n")
        self.write("logicaldoc-gui/src/main/java/G.java", f"import {GWT};\n")
        self.assertEqual([], self.problems())

    def test_qualified_names_in_code_reported(self):
        name = "healdan-core/src/main/java/M.java"
        self.write(name, "package m;\nclass M {\n  void f() {\n"
                         f"    try {{ }} catch ({GUI} e) {{ }}\n"
                         "    Object o = com.google.gwt.core.client.GWT.create(null);\n"
                         "    Object p = com.logicaldoc.gui\n        .common.client.Session.get();\n  }\n}\n")
        self.assertEqual([f"{name}:4: names {GUI}",
                          f"{name}:5: names com.google.gwt.core.client.GWT.create",
                          f"{name}:6: names com.logicaldoc.gui"], self.problems())

    def test_strings_text_blocks_and_chars_pass(self):
        self.write("healdan-core/src/main/java/N.java",
                   "class N {\n"
                   f"  Class<?> c = Class.forName(\"{GUI}\");\n"
                   f"  String s = \"a \\\" {GWT}\";\n"
                   f"  String t = \"\"\"\n    {GUI}\n    \"\"\";\n"
                   f"  char q = '\"'; String u = \"// {GUI}\";\n"
                   "  /* com.logicaldoc.gui.X\n     com.google.gwt.Y */\n}\n")
        self.assertEqual([], self.problems())

    def test_lines_counted_at_line_feeds_only(self):
        # U+0085, form feed and \x1c to \x1e aren't line breaks in Java; 0x85 is inside UTF-8's "Å" (C3 85)
        name = "healdan-core/src/main/java/O.java"
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes("// Å import com.logicaldoc.gui.X;\n\f\x1c\n".encode("utf-8")
                         + f"import {GUI};\n".encode("utf-8"))
        subprocess.run(["git", "add", name], cwd=self.repo, check=True)
        self.assertEqual([f"{name}:3: imports {GUI}"], self.problems())

    def test_names_of_lookalike_packages_pass(self):
        self.write("healdan-core/src/main/java/P.java",
                   "class P { Object a = com.logicaldoc.guidance.X.Y; Object b = org.com.logicaldoc.gui.Z; }\n")
        self.assertEqual([], self.problems())

    def test_non_java_and_untracked_files_ignored(self):
        self.write("healdan-core/src/main/resources/a.txt", f"import {GUI};\n")
        self.write("healdan-core/src/main/java/H.java", f"import {GUI};\n", track=False)
        self.assertEqual([], self.problems())

    def test_exempt_file_passes(self):
        name = "healdan-core/src/main/java/I.java"
        self.write(name, f"import {GUI};\n")
        checker.EXEMPT = {name: "reason"}
        self.assertEqual([], self.problems())

    def test_exempt_entry_for_missing_file_fails(self):
        checker.EXEMPT = {"healdan-core/src/main/java/Gone.java": "reason"}
        problems = self.problems()
        self.assertEqual(1, len(problems))
        self.assertTrue(problems[0].startswith("healdan-core/src/main/java/Gone.java: "), problems[0])
        self.assertIn("EXEMPT", problems[0])

    def test_exempt_entry_without_import_fails(self):
        name = "healdan-core/src/main/java/J.java"
        self.write(name, "class J {}\n")
        checker.EXEMPT = {name: "reason"}
        problems = self.problems()
        self.assertEqual(1, len(problems))
        self.assertIn("EXEMPT", problems[0])

    def test_main_exit_codes(self):
        self.write("healdan-core/src/main/java/K.java", "class K {}\n")
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(0, checker.main([str(self.repo)]))
        self.write("healdan-core/src/main/java/L.java", f"import {GUI};\n")
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            self.assertEqual(1, checker.main([str(self.repo)]))
        self.assertEqual(f"healdan-core/src/main/java/L.java:1: imports {GUI}\n", out.getvalue())

    def test_exempt_starts_empty(self):
        self.assertEqual({}, self._exempt)

    def test_current_repo_passes(self):
        checker.EXEMPT = self._exempt
        self.assertEqual([], checker.find_problems(_scripts.REPO))


if __name__ == "__main__":
    unittest.main()
