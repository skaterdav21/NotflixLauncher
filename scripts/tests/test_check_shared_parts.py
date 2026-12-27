from __future__ import annotations

import unittest

from check_hardcoded import grown
from check_shared_parts import KINDS, OWN, counts

BY_HAND = """
@Composable
fun MyButton(focused: Boolean) {
    Button(onClick = {}, shape = ButtonDefaults.shape(RoundedCornerShape(9.dp))) { Text("x", fontFamily = Mine) }
    Box(Modifier.border(skinControlRing(2.dp), CircleShape))
}
"""


class SharedParts(unittest.TestCase):
    def test_a_home_made_button_corner_font_and_ring_are_refused(self):
        self.assertEqual({"highlights": 1, "buttons": 1, "corners": 1, "fonts": 1, "dates": 0, "sizes": 0, "tiles": 0, "keysonly": 0, "textboxes": 0}, counts(BY_HAND))
        self.assertEqual(1, len(grown({"New.kt": counts(BY_HAND)}, {}, KINDS)))

    def test_the_shared_parts_are_fine(self):
        code = 'NuvioActionButton("x", {})\nBox(Modifier.nuvioRowLook(true, RoundedCornerShape(NuvioTheme.radii.md)))\nfun Card(a: Int) = 1'
        self.assertEqual(0, counts(code)["buttons"] - 1)  # "fun Card(" reads as one: a page has no part of that name
        self.assertEqual((0, 0, 0), tuple(counts(code)[k] for k in ("highlights", "corners", "fonts")))

    def test_a_tab_or_button_with_a_size_of_its_own_is_refused(self):
        self.assertEqual(1, counts('NuvioTab("Saved", true, {},\n    modifier = Modifier.padding(4.dp).height(40.dp))')["sizes"])
        self.assertEqual(1, counts("MuiPill(text, false, Modifier.size(width = 90.dp, height = 40.dp), onClick = {})")["sizes"])
        self.assertEqual(0, counts('NuvioTab("Saved", true, {})\nBox(Modifier.height(40.dp))')["sizes"])
        self.assertEqual(0, counts("NuvioTab(name, on, {}, Modifier.fillMaxWidth().weight(1f))")["sizes"])

    def test_a_tile_with_a_size_of_its_own_is_refused(self):
        self.assertEqual(1, counts("NuvioTile(onClick = open, modifier = Modifier.width(180.dp)) { Art() }")["tiles"])
        self.assertEqual(1, counts("MuiFocusBox(Modifier.size(width = 182.dp, height = 74.dp), card = true, onClick = open) {}")["tiles"])
        self.assertEqual(1, counts("Box(\n    Modifier.width(if (upright) 110.dp else 210.dp)\n        .nuvioTileLook(focused, shape)\n)")["tiles"])
        self.assertEqual(0, counts("NuvioTile(onClick = open, modifier = Modifier.width(size.width)) { Icon(Modifier.size(24.dp)) }")["tiles"])
        self.assertEqual(0, counts("MuiFocusBox(Modifier.size(40.dp), onClick = open) {}")["tiles"])

    def test_a_date_in_one_regions_order_is_refused(self):
        self.assertEqual(1, counts('SimpleDateFormat("EEE d MMM", locale)')["dates"])
        self.assertEqual(0, counts('SimpleDateFormat(datePattern("EEEdMMM"), locale)')["dates"])

    def test_a_text_box_some_remotes_get_stuck_in_is_refused(self):
        box = "BasicTextField(value = v, onValueChange = { v = it }, modifier = Modifier.fillMaxWidth())"
        self.assertEqual(1, counts(box)["textboxes"])
        self.assertEqual(1, counts(box.replace("Basic", ""))["textboxes"])
        self.assertEqual(0, counts(box.replace("fillMaxWidth()", "fillMaxWidth().textBoxKeys()"))["textboxes"])
        self.assertEqual(0, counts("NuvioTextField(value = v, onValueChange = { v = it })")["textboxes"])

    def test_something_only_a_remote_can_use_is_refused(self):
        keys = "Box(Modifier.onKeyEvent { ok(it) }.focusable()) { Text(name) }"
        self.assertEqual(1, counts(keys)["keysonly"])
        self.assertEqual(0, counts(keys.replace(".focusable()", ".mobileTap(open).focusable()"))["keysonly"])
        self.assertEqual(0, counts("Box(Modifier.clickable(onClick = open))")["keysonly"])

    def test_comments_and_marked_lines_are_left_out(self):
        self.assertFalse(any(counts("// Button(onClick)\nCard(onClick = x) // theme-check: ok: a sample").values()))

    def test_only_the_parts_themselves_are_excused(self):
        self.assertTrue(OWN.search("app/src/main/java/com/nuvio/tv/ui/components/NuvioTile.kt"))
        self.assertFalse(OWN.search("app/src/main/java/com/nuvio/tv/livetv/mui/MuiKit.kt"))


if __name__ == "__main__":
    unittest.main()
