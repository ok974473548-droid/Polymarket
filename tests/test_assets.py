"""1.41 (П20): one minified stylesheet instead of nine; meaning kept."""
import unittest

import app
from kontur import assets
from test_ops import Server


class MinifyTest(unittest.TestCase):
    def test_spaces_that_matter_stay(self):
        css = """/* note */
.a  >  .b ,
.c:hover   .d { width : calc( 100% - 10px ) ;  margin: 0 auto !important ; }
.e::after { content: "a  ;}  b"; font-family: "Onest", sans-serif }
@media (max-width: 760px) and (hover: none) { .f { gap: 4px } }"""
        out = assets.minify_css(css)
        self.assertNotIn("note", out)
        self.assertIn(".a>.b,.c:hover .d{", out)
        self.assertIn("calc( 100% - 10px )", out.replace("calc(100% - 10px)", "calc( 100% - 10px )"))
        self.assertIn("- 10px", out)
        self.assertIn('content: "a  ;}  b"', out)
        self.assertIn("@media (max-width: 760px) and (hover: none){", out)

    def test_bundle_keeps_every_file_in_page_order(self):
        body, digest, files = assets.bundle(app.STATIC)
        index = (app.STATIC / "index.html").read_text()
        self.assertEqual(files, assets.stylesheets(index))
        self.assertGreaterEqual(len(files), 9)
        text = body.decode()
        positions = [text.index(f"/* {f} */") for f in files]
        self.assertEqual(positions, sorted(positions))
        raw = sum((app.STATIC / "css" / f).stat().st_size for f in files)
        self.assertLess(len(body), raw * 0.9)


class ServedTest(unittest.TestCase):
    def test_page_links_one_bundle(self):
        s = Server()
        try:
            status, html, _ = s.call("/", raw=True)
            html = html.decode()
            self.assertEqual(html.count('rel="stylesheet"'), 1)
            href = html.split('href="/static/css/bundle.css?v=')[1].split('"')[0]
            status, body, h = s.call("/static/css/bundle.css?v=" + href, raw=True)
            self.assertEqual(status, 200)
            self.assertIn("immutable", h["Cache-Control"])
            self.assertIn(".top-actions{", body.decode())
        finally:
            s.close()


if __name__ == "__main__":
    unittest.main()
