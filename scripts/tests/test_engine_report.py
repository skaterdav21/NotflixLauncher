import unittest

from engine_report import errors, report, stale_files

STALE = """> Task :prepareEngineSources FAILED
SmartTube changed files we keep our own version of:
  youtubeapi/com/liskovsoft/A.kt (SmartTube's is now 6dab16cea34c9774eb1ba00525baca553f1b70ae)
  sharedutils/com/liskovsoft/B.java (SmartTube's is now missing)
"""


class EngineReportTest(unittest.TestCase):
    def test_names_the_files_to_merge(self):
        self.assertEqual(["sharedutils/com/liskovsoft/B.java", "youtubeapi/com/liskovsoft/A.kt"], stale_files(STALE))
        text = report("a" * 40, "b" * 40, ["1 2026-12-21 fix"], STALE, False)
        self.assertIn("needs merging by hand", text)
        self.assertIn("- [ ] `youtubeapi/com/liskovsoft/A.kt`", text)

    def test_a_build_that_passed_lists_no_errors(self):
        text = report("a" * 40, "b" * 40, ["x"], "e: old line", True)
        self.assertIn("It builds", text)
        self.assertNotIn("### Errors", text)

    def test_compile_errors_are_shown_once_without_paths(self):
        log = "e: file:///home/runner/x/Foo.kt:3:1 Unresolved reference\n" * 2
        self.assertEqual(["e: Foo.kt:3:1 Unresolved reference"], errors(log))

    def test_changed_scripts_are_listed(self):
        text = report("a" * 40, "b" * 40, ["x"], "", True, ["youtubeapi/src/main/assets/a.js"])
        self.assertIn("- [ ] `youtubeapi/src/main/assets/a.js`", text)

    def test_other_peoples_words_stay_in_the_code_block(self):
        text = report("a" * 40, "b" * 40, ["1 d ``` @someone # big"], "", True)
        self.assertEqual(2, text.count("```"))


if __name__ == "__main__":
    unittest.main()
