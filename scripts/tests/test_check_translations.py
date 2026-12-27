import unittest

import check_translations as ct


def res(english, german, spanish=None, latin=None):
    fill = "".join(f'<string name="f{i}">x</string>' for i in range(ct.MIN_TEXTS))
    row = lambda texts: fill + "".join(f'<string name="{k}">{v}</string>' for k, v in texts.items())
    folders = {"values": english, "values-de": german}
    if spanish is not None:
        folders.update({"values-es": spanish, "values-b+es+419": latin or {}})
    return ct.texts([(f"app/src/main/res/{f}/strings.xml", row(t)) for f, t in folders.items()])


class LeftBehindTest(unittest.TestCase):
    def test_reworded_english_needs_a_new_translation(self):
        before = res({"a": "Menu Bar", "b": "Same"}, {"a": "Menü", "b": "Gleich"})
        self.assertEqual([("a", "reworded", ["values-de"])],
                         ct.left_behind(before, res({"a": "Sidebar", "b": "Same"}, {"a": "Menü", "b": "Gleich"})))
        self.assertEqual([], ct.left_behind(before, res({"a": "Sidebar", "b": "Same"}, {"a": "Seitenleiste", "b": "Gleich"})))

    def test_new_text_and_regional_fallback(self):
        before = res({}, {}, {}, {})
        now = res({"a": "Hide"}, {}, {"a": "Ocultar"}, {})
        self.assertEqual([("a", "new", ["values-de"])], ct.left_behind(before, now))
        self.assertEqual([], ct.left_behind(before, now, ok={"a"}))

    def test_quotes_and_links_do_not_count(self):
        before = res({"a": "Hide", "b": "One"}, {"a": "Aus", "b": "Eins"})
        self.assertEqual([], ct.left_behind(before, res({"a": '"Hide"', "b": "@string/a"}, {"a": "Aus", "b": "Eins"})))


if __name__ == "__main__":
    unittest.main()
