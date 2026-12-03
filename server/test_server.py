import tempfile
import threading
import unittest
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import server

TOKEN = "secret"


def req(srv, path, data=None, headers=None):
    r = urllib.request.Request(f"http://127.0.0.1:{srv.server_port}{path}", data=data, headers=headers or {})
    return urllib.request.urlopen(r)


class ServerTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.srv = server.make_server(self.dir, TOKEN, "127.0.0.1", 0)
        threading.Thread(target=self.srv.serve_forever, daemon=True).start()
        self.addCleanup(self.srv.server_close)
        self.addCleanup(self.srv.shutdown)

    def upload(self, name="a.jpg", data=b"jpegbytes", token=TOKEN):
        return req(self.srv, "/upload", data, {"X-Token": token, "X-Filename": urllib.parse.quote(name, safe="")})  # the app URL-encodes too

    def code(self, fn):
        try:
            return fn().status
        except urllib.error.HTTPError as e:
            return e.code

    def test_upload_then_listed_and_servable(self):
        name = self.upload("사진 1.jpg").read().decode()
        page = req(self.srv, f"/?t={TOKEN}").read().decode()
        self.assertIn("사진 1장", page)
        self.assertIn(urllib.parse.quote(name), page)
        self.assertEqual(req(self.srv, f"/photos/{urllib.parse.quote(name)}?t={TOKEN}").read(), b"jpegbytes")

    def test_bad_token_rejected_everywhere(self):
        self.assertEqual(self.code(lambda: self.upload(token="nope")), 401)
        self.assertEqual(self.code(lambda: req(self.srv, "/?t=nope")), 401)
        self.assertEqual(list(self.dir.iterdir()), [])

    def test_filename_cannot_escape_dir_or_use_bad_extension(self):
        self.upload("../../evil.jpg")
        self.assertEqual([p.parent for p in self.dir.iterdir()], [self.dir])
        self.assertEqual(self.code(lambda: self.upload("x.sh")), 400)

    def test_get_traversal_is_404(self):
        self.assertEqual(self.code(lambda: req(self.srv, f"/photos/..%2Fserver.py?t={TOKEN}")), 404)

    def test_same_name_twice_keeps_both(self):
        self.upload("a.jpg", b"1")
        self.upload("a.jpg", b"2")
        self.assertEqual(len(list(self.dir.iterdir())), 2)


if __name__ == "__main__":
    unittest.main()
