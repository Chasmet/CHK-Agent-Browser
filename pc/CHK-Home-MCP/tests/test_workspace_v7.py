"""Public MCP schema and routing without a running phone."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from android_tools import catalog, route


class WorkspaceTools(unittest.TestCase):
    def test_new_routes_and_round_trip(self):
        operations = [
            ("download", dict(command="start", id="video", workspace_path="film.mp4",
                              url="https://example.org/film.mp4", size=5_000_000_000, sha256="d"*64)),
            ("download", dict(command="status", id="video")),
            ("download", dict(command="cancel", id="video")),
            ("audit", dict(command="start", id="scan", folder="Documents", min_bytes=0, duplicates=True)),
            ("audit", dict(command="status", id="scan", view="duplicates", offset=30, limit=10)),
            ("trash_manage", dict(command="inspect", limit=20)),
            ("trash_manage", dict(command="review", snapshot="s", all=True)),
            ("trash_manage", dict(command="review", snapshot="s", ids=["one"])),
        ]
        props = next(x for x in catalog() if x["name"] == "android_files")["inputSchema"]["properties"]
        for operation, payload in operations:
            fields = dict(operation=operation, **payload)
            self.assertTrue(set(fields) <= set(props))
            self.assertIn(operation, props["operation"]["enum"])
            self.assertIn(payload["command"], props["command"]["enum"])
            expected = dict(payload)
            expected["operation"] = expected.pop("command")
            self.assertEqual(route("android_files", fields), ("files_"+operation, expected))
            self.assertEqual(fields["operation"], operation)

    def test_offset_is_not_truncated(self):
        cursor = 16 << 32
        self.assertEqual(route("android_files", dict(operation="read_text", path="doc.pdf", offset=cursor)),
                         ("files_read_text", dict(path="doc.pdf", offset=cursor)))

    def test_no_implicit_download_or_remote_purge(self):
        for params in (dict(operation="download"), dict(operation="audit", command="start"),
                       dict(operation="download", command="start", id="x"),
                       dict(operation="trash_manage", command="delete", all=True)):
            with self.assertRaises(ValueError):
                route("android_files", params)
