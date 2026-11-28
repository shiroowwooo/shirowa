"""Unit and integration smoke tests for the standalone workspace memory tool.

Run with: python3 -m unittest discover -s scripts/tests -p 'test_workspace_memory.py' -v
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from tools.workspace_memory.codebase_map import refresh_map  # noqa: E402
from tools.workspace_memory.config import MemoryConfig  # noqa: E402
from tools.workspace_memory.context import build_context  # noqa: E402
from tools.workspace_memory.documents import stable_id  # noqa: E402
from tools.workspace_memory.frontmatter import split  # noqa: E402
from tools.workspace_memory.reflection import reflect  # noqa: E402
from tools.workspace_memory.store import MemoryStore  # noqa: E402
from tools.workspace_memory.suggestions import suggest_next_steps  # noqa: E402


class MemoryTestCase(unittest.TestCase):
    def setUp(self) -> None:
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.config = MemoryConfig.load(directory=self.root / ".ai-memory", root=self.root)
        self.store = MemoryStore(self.config)


class PersistenceTests(MemoryTestCase):
    def test_initialize_creates_human_readable_frontmatter_files(self) -> None:
        for name in ("MEMORY.md", "SESSION_LOG.md", "DECISIONS.md", "CODEBASE_MAP.md"):
            path = self.config.directory / name
            self.assertTrue(path.is_file(), name)
            meta, body = split(path.read_text(encoding="utf-8"))
            self.assertEqual(meta["schema"], "shirowa-workspace-memory/1")
            self.assertEqual(meta["file"], name)
            self.assertEqual(meta["entries"], 0)
            self.assertIn(f"# {name}", body)

    def test_write_read_update_forget_round_trip(self) -> None:
        entry = self.store.write(
            "decision",
            "Use Room for local persistence",
            "Room stores library, chapters, and reading progress locally.",
            tags=("android", "room"),
        )
        self.assertEqual(entry.file, "DECISIONS.md")
        self.assertEqual(len(self.store.read(entry_id=entry.id)), 1)
        self.assertEqual(self.store.read(entry_id=entry.id)[0].tags, ("android", "room"))

        updated = self.store.update(entry.id, body="Room also stores queued downloads.")
        self.assertIsNotNone(updated)
        self.assertNotEqual(updated.fingerprint, entry.fingerprint)
        self.assertEqual(updated.created, entry.created)
        self.assertGreaterEqual(updated.updated, entry.updated)

        reopened = MemoryStore(self.config)
        self.assertEqual(reopened.read(entry_id=entry.id)[0].body, "Room also stores queued downloads.")
        self.assertEqual(self.store.forget(entry_id=entry.id), 1)
        self.assertEqual(reopened.read(entry_id=entry.id), [])
        meta, _ = split((self.config.directory / "DECISIONS.md").read_text(encoding="utf-8"))
        self.assertEqual(meta["entries"], 0)

    def test_invalid_writes_are_rejected(self) -> None:
        with self.assertRaises(ValueError):
            self.store.write("fact", "Title", "Body", file="../../escape.md")
        with self.assertRaises(ValueError):
            self.store.write("fact", "", "Body")
        with self.assertRaises(ValueError):
            self.store.forget()

    def test_many_writes_remain_parseable(self) -> None:
        for index in range(25):
            self.store.write("fact", f"Fact {index}", f"Durable statement number {index}.")
        reopened = MemoryStore(self.config)
        self.assertEqual(len(reopened.read(file="MEMORY.md")), 25)
        meta, _ = split((self.config.directory / "MEMORY.md").read_text(encoding="utf-8"))
        self.assertEqual(meta["entries"], 25)

    def test_forget_by_fingerprint(self) -> None:
        entry = self.store.write("fact", "Local files stay private", "Memory files never leave the device.")
        self.assertEqual(self.store.forget(fingerprint_value=entry.fingerprint), 1)
        self.assertEqual(self.store.counts()["MEMORY.md"], 0)


class DeduplicationTests(MemoryTestCase):
    def test_add_if_new_skips_identical_and_near_identical_entries(self) -> None:
        candidate = {
            "kind": "fact",
            "title": "Archive imports are capped at 500 pages",
            "body": "Imports cap page count at 500 to bound decode memory use.",
            "tags": ("archive",),
        }
        first = self.store.add_if_new(candidate)
        self.assertIsNotNone(first)
        self.assertIsNone(self.store.add_if_new(candidate))
        near = dict(candidate, title="Archive import page cap")
        self.assertIsNone(self.store.add_if_new(near, threshold=0.80))
        distinct = {
            "kind": "fact",
            "title": "Tall pages use region decoding",
            "body": "Vertical webtoon strips are decoded with BitmapRegionDecoder.",
        }
        self.assertIsNotNone(self.store.add_if_new(distinct))
        self.assertEqual(self.store.counts()["MEMORY.md"], 2)

    def test_reflection_extracts_and_skips_duplicates(self) -> None:
        text = "\n".join(
            [
                "[fact] Room holds library and chapter state",
                "[preference] Keep downloads in app-private storage",
                "[bug-fix] Fixed retry resetting progress to zero",
                "Remember that backup ZIPs are portable",
                "an unmarked line that should be ignored",
            ]
        )
        result = reflect(self.store, text)
        self.assertEqual(len(result.created), 4)
        self.assertEqual(result.skipped, 0)
        self.assertEqual(self.store.counts()["DECISIONS.md"], 1)
        second = reflect(self.store, text)
        self.assertEqual(len(second.created), 0)
        self.assertEqual(second.skipped, 4)
        session = reflect(self.store, "", session_summary="Reviewed archive safety and added smoke tests.")
        self.assertEqual(len(session.created), 1)
        self.assertEqual(self.store.counts()["SESSION_LOG.md"], 1)


class RetrievalTests(MemoryTestCase):
    def setUp(self) -> None:
        super().setUp()
        self.store.write(
            "decision",
            "Use Room for local persistence",
            "Room holds library, chapters, and reading progress in a local SQLite database.",
            tags=("android", "room"),
        )
        self.store.write(
            "preference",
            "Use a dark reader palette",
            "The reader uses a dark palette for comfortable night reading.",
            tags=("ui",),
        )
        self.store.write(
            "fact",
            "Downloads run in WorkManager",
            "WorkManager queues HTTPS page downloads under network constraints.",
            tags=("downloads",),
        )

    def test_hybrid_search_ranks_relevant_entry_first(self) -> None:
        results = self.store.search("Room library database persistence", top_k=3)
        self.assertEqual(len(results), 3)
        self.assertTrue(results[0].entry.title.startswith("Use Room"))
        self.assertGreater(results[0].score, results[1].score)
        self.assertTrue(all(0.0 <= result.score <= 1.0 for result in results))
        self.assertTrue(all(result.lexical >= 0 and result.semantic >= 0 for result in results))

    def test_hashed_semantic_similarity_supports_fuzzy_queries(self) -> None:
        results = self.store.search("persistant libary sqlite", top_k=3)
        titles = [result.entry.title for result in results]
        self.assertIn("Use Room for local persistence", titles[:2])

    def test_context_respects_budget_and_top_k(self) -> None:
        for index in range(8):
            self.store.write("fact", f"Fact number {index}", "Detailed statement. " * 40)
        context = self.store.context("Fact number", max_chars=350, top_k=5)
        self.assertLessEqual(len(context), 350)
        self.assertTrue(context.startswith("# Retrieved workspace memory"))
        self.assertIn("Fact number", context)
        self.assertEqual(build_context([], max_chars=100), "")
        self.assertLessEqual(len(self.store.context("Room", max_chars=60)), 60)

    def test_search_respects_top_k_and_file_filter(self) -> None:
        self.assertEqual(len(self.store.search("Room", top_k=1)), 1)
        results = self.store.search("Room", files=("MEMORY.md",))
        self.assertTrue(all(result.entry.file == "MEMORY.md" for result in results))


class CodebaseMapTests(MemoryTestCase):
    def _write_source(self) -> None:
        source = self.root / "app" / "importer" / "ArchiveImporter.kt"
        source.parent.mkdir(parents=True)
        source.write_text(
            "package app.shirowa.importer\n\nclass ArchiveImporter {\n"
            "    fun importArchive(path: String) { }\n}\n\nfun main(args: Array<String>) { }\n",
            encoding="utf-8",
        )
        test = self.root / "scripts" / "tests" / "test_archive_smoke.py"
        test.parent.mkdir(parents=True)
        test.write_text("def test_archive():\n    assert True\n", encoding="utf-8")
        subprocess.run(["git", "init", "-q", str(self.root)], check=False, capture_output=True)
        subprocess.run(["git", "-C", str(self.root), "add", "."], check=False, capture_output=True)
        subprocess.run(
            ["git", "-C", str(self.root), "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
             "commit", "-q", "-m", "Add importer smoke fixture"],
            check=False,
            capture_output=True,
        )

    def test_map_generation_refresh_and_staleness(self) -> None:
        self._write_source()
        self.assertTrue(refresh_map(self.store, root=self.root, force=True))
        body = self.store.read(file="CODEBASE_MAP.md")[0].body
        for fragment in (
            "## File tree", "ArchiveImporter.kt", "class ArchiveImporter",
            "## Entry points", "## Recent git history", "Add importer smoke fixture",
        ):
            self.assertIn(fragment, body)
        self.assertFalse(refresh_map(self.store, root=self.root))
        self.assertTrue(refresh_map(self.store, root=self.root, force=True))


class SuggestionTests(MemoryTestCase):
    def test_bug_task_produces_concrete_follow_ups(self) -> None:
        source = self.root / "app" / "importer" / "ArchiveImporter.kt"
        source.parent.mkdir(parents=True)
        source.write_text("class ArchiveImporter {\n    fun parse() {}\n}\n", encoding="utf-8")
        refresh_map(self.store, root=self.root, force=True)
        self.store.write(
            "decision",
            "Keep archive imports bounded",
            "Archive extraction is capped by page count and total bytes.",
        )
        suggestions = suggest_next_steps(
            self.store, "Fix a crash in ArchiveImporter parsing", max_suggestions=3
        )
        self.assertTrue(2 <= len(suggestions) <= 3)
        titles = {item["title"] for item in suggestions}
        self.assertIn("Inspect related files", titles)
        self.assertIn("Add a regression test", titles)
        self.assertTrue(all(item["action"] for item in suggestions))
        self.assertIn("ArchiveImporter.kt", suggestions[0]["action"])

    def test_unrelated_task_still_gets_two_actions(self) -> None:
        suggestions = suggest_next_steps(self.store, "General cleanup", max_suggestions=3)
        self.assertGreaterEqual(len(suggestions), 2)
        self.assertTrue(all("action" in item and "why" in item for item in suggestions))


class McpAndCliIntegrationTests(MemoryTestCase):
    def _run_cli(self, arguments: list[str], stdin: str | None = None) -> subprocess.CompletedProcess[str]:
        env = os.environ.copy()
        env["PYTHONPATH"] = str(REPO_ROOT) + os.pathsep + env.get("PYTHONPATH", "")
        return subprocess.run(
            [sys.executable, "-m", "tools.workspace_memory", "--dir", str(self.config.directory), *arguments],
            cwd=REPO_ROOT,
            env=env,
            input=stdin,
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )

    def test_cli_write_search_context_and_reflect(self) -> None:
        written = self._run_cli([
            "write", "--kind", "fact", "--title", "CLI writes durable memory",
            "--body", "A CLI call writes to the configured memory directory.",
        ])
        self.assertEqual(written.returncode, 0, written.stderr)
        read = self._run_cli(["read", "--file", "MEMORY", "--json"])
        self.assertEqual(read.returncode, 0, read.stderr)
        self.assertEqual(json.loads(read.stdout)[0]["title"], "CLI writes durable memory")
        found = self._run_cli(["search", "durable memory CLI"])
        self.assertIn("CLI writes durable memory", found.stdout)
        context = self._run_cli(["context", "CLI", "--max-chars", "200"])
        self.assertLessEqual(len(context.stdout), 201)
        reflected = self._run_cli(["reflect", "--input", "-", "--session", "Verified CLI round trip."], "[fact] CLI reflection stores facts\n")
        self.assertEqual(reflected.returncode, 0, reflected.stderr)
        self.assertIn("created=2", reflected.stdout)
        self.assertIn("[fact] CLI reflection stores facts", reflected.stdout)

    def test_mcp_stdio_handshake_and_tools(self) -> None:
        env = os.environ.copy()
        env["AI_MEMORY_DIR"] = str(self.config.directory)
        env["PYTHONPATH"] = str(REPO_ROOT) + os.pathsep + env.get("PYTHONPATH", "")
        title = "MCP bridge writes this fact"
        messages = [
            {"jsonrpc": "2.0", "id": 1, "method": "initialize",
             "params": {"protocolVersion": "2024-11-05", "capabilities": {}}},
            {"jsonrpc": "2.0", "method": "notifications/initialized"},
            {"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
            {"jsonrpc": "2.0", "id": 3, "method": "tools/call",
             "params": {"name": "memory_write", "arguments": {
                 "kind": "fact", "title": title, "body": "The MCP client and CLI share one project brain."}}},
            {"jsonrpc": "2.0", "id": 4, "method": "tools/call",
             "params": {"name": "memory_search", "arguments": {"query": "MCP shared project brain", "top_k": 3}}},
            {"jsonrpc": "2.0", "id": 5, "method": "tools/call",
             "params": {"name": "memory_forget", "arguments": {
                 "id": stable_id("MEMORY.md", title)}}},
            {"jsonrpc": "2.0", "id": 6, "method": "ping"},
        ]
        completed = subprocess.run(
            [sys.executable, "-m", "tools.workspace_memory", "serve"],
            cwd=REPO_ROOT,
            env=env,
            input="\n".join(json.dumps(message) for message in messages) + "\n",
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )
        self.assertEqual(completed.returncode, 0, completed.stderr)
        responses = [json.loads(line) for line in completed.stdout.splitlines()]
        self.assertEqual(len(responses), 6)
        by_id = {response["id"]: response for response in responses}
        self.assertEqual(by_id[1]["result"]["serverInfo"]["name"], "shirowa-workspace-memory")
        tool_names = {tool["name"] for tool in by_id[2]["result"]["tools"]}
        self.assertTrue(
            {"memory_read", "memory_write", "memory_update", "memory_search", "memory_forget"}
            <= tool_names
        )
        self.assertIn(title, by_id[4]["result"]["content"][0]["text"])
        self.assertIn("Removed 1", by_id[5]["result"]["content"][0]["text"])
        self.assertEqual(by_id[6]["result"], {})

    def test_mcp_unknown_method_returns_json_rpc_error(self) -> None:
        env = os.environ.copy()
        env["AI_MEMORY_DIR"] = str(self.config.directory)
        env["PYTHONPATH"] = str(REPO_ROOT) + os.pathsep + env.get("PYTHONPATH", "")
        completed = subprocess.run(
            [sys.executable, "-m", "tools.workspace_memory", "serve"],
            cwd=REPO_ROOT,
            env=env,
            input='{"jsonrpc":"2.0","id":9,"method":"nope"}\nnot json\n',
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )
        responses = [json.loads(line) for line in completed.stdout.splitlines()]
        self.assertEqual(responses[0]["error"]["code"], -32601)
        self.assertEqual(responses[1]["error"]["code"], -32700)

    def test_config_environment_and_bounds(self) -> None:
        (self.config.directory / "config.json").write_text(
            json.dumps({"top_k": 999, "context_budget_chars": "invalid", "embedding_dim": 8}),
            encoding="utf-8",
        )
        os.environ["AI_MEMORY_DIR"] = str(self.config.directory)
        try:
            loaded = MemoryConfig.load(root=self.root)
        finally:
            os.environ.pop("AI_MEMORY_DIR", None)
        self.assertEqual(loaded.directory, self.config.directory)
        self.assertEqual(loaded.top_k, 20)
        self.assertEqual(loaded.embedding_dim, 16)
        self.assertEqual(loaded.context_budget_chars, 2200)


if __name__ == "__main__":
    unittest.main(verbosity=2)
