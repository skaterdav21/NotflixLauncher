from __future__ import annotations

import unittest

from check_clipping import problems


class ClippingTest(unittest.TestCase):
    def bad(self, code: str):
        self.assertEqual(len(problems(code)), 1, code)

    def fine(self, code: str):
        self.assertEqual(problems(code), [], code)

    def test_a_scrolling_row_needs_room_at_both_ends(self):
        self.bad("Row(Modifier.horizontalScroll(rememberScrollState())) {}")
        self.bad("Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = ROOM)) {}")
        self.bad("Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = ROOM)) {}")
        self.fine("Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = ROOM)) {}")
        self.fine("Row(Modifier.horizontalScroll(s).padding(start = ROOM, end = ROOM)) {}")
        self.fine("Row(Modifier.horizontalScroll(s).padding(ROOM)) {}")

    def test_room_outside_the_scroll_does_not_help(self):
        self.bad("Row(Modifier.padding(horizontal = ROOM).horizontalScroll(s)) {}")

    def test_other_calls_may_sit_between(self):
        self.fine("Modifier.horizontalScroll(s)\n    .onFocusChanged { a = it.hasFocus }\n    // Room\n    .padding(horizontal = ROOM)")
        self.fine("(if (phone) Modifier.horizontalScroll(s) else Modifier).padding(start = 1.dp, end = 2.dp)")

    def test_lazy_rows(self):
        self.bad("LazyRow { items(a) {} }")
        self.bad("LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {}")
        self.fine("LazyRow(contentPadding = PaddingValues(horizontal = ROOM)) {}")
        self.fine("import androidx.compose.foundation.lazy.LazyRow\n// LazyRow(\nfun a() {}")

    def test_marked_on_purpose(self):
        self.fine("// clip-check: ok: only text\nLazyRow { }")
        self.fine("LazyRow { } // clip-check: ok: only text")


if __name__ == "__main__":
    unittest.main()
