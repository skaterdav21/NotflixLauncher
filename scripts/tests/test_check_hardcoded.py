from __future__ import annotations

import unittest

from check_hardcoded import counts, problems


def kinds(code: str) -> tuple[int, int, int]:
    n = counts(code)
    return n["text"], n["sizes"], n["colours"]


class CountsTest(unittest.TestCase):
    def test_counts_each_kind(self):
        self.assertEqual(kinds('Text("Hello there", fontSize = 14.sp, color = Color(0xFF112233))'), (1, 1, 1))

    def test_named_arguments_and_menu_rows(self):
        self.assertEqual(kinds('NuvioMenuRow(label = "Open now", onClick = {})'), (1, 0, 0))
        self.assertEqual(kinds('Icon(x, contentDescription = "Close")'), (1, 0, 0))

    def test_theme_and_resources_are_fine(self):
        code = 'Text(stringResource(R.string.app_name), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary)'
        self.assertEqual(kinds(code), (0, 0, 0))

    def test_text_without_words_is_fine(self):
        self.assertEqual(kinds('Text("$count")'), (0, 0, 0))
        self.assertEqual(kinds('Text("${a.name} · ${b}")'), (0, 0, 0))
        self.assertEqual(kinds('Text("▶")'), (0, 0, 0))

    def test_white_and_transparent(self):
        self.assertEqual(kinds('Modifier.background(Color.White)'), (0, 0, 1))
        self.assertEqual(kinds('Modifier.background(Color.Transparent)'), (0, 0, 0))

    def test_comments_are_skipped(self):
        self.assertEqual(kinds('// Text("Hello there") 12.sp Color.White'), (0, 0, 0))
        self.assertEqual(kinds('/**\n * Text("Hello there") Color.White\n */\nval a = 1'), (0, 0, 0))
        self.assertEqual(kinds('val url = "http://example.com" // 12.sp'), (0, 0, 0))

    def test_marked_lines_and_files(self):
        self.assertEqual(kinds('Box(Modifier.background(Color.White)) // theme-check: ok: QR code'), (0, 0, 0))
        self.assertEqual(kinds('// theme-check: off\nval A = Color(0xFF112233)'), (0, 0, 0))


class ProblemsTest(unittest.TestCase):
    def test_growth_fails_and_less_is_fine(self):
        now = {"a.kt": {"text": 2, "sizes": 1, "colours": 0}, "b.kt": {"text": 0, "sizes": 0, "colours": 1}}
        known = {"a.kt": {"text": 1, "sizes": 3, "colours": 0}}
        found = problems(now, known)
        self.assertEqual(len(found), 2)
        self.assertIn("a.kt: text 1 -> 2", found[0])
        self.assertIn("b.kt: colours 0 -> 1", found[1])


if __name__ == "__main__":
    unittest.main()
