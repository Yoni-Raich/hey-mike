import json
import unittest
from unittest.mock import patch

from tools import workflow


def props(name, code):
    return f"versionName={name}\nversionCode={code}\n"


DEV = props("0.19.0-dev.1301", 1301)
MAIN = props("0.18.0", 1300)
NEXT = props("0.19.0", 1302)


class WorkflowTest(unittest.TestCase):
    def test_audit_separates_local_remote_and_retained_work(self):
        refs = ["heads/dev", "remotes/origin/main", "remotes/origin/HEAD",
                "heads/feat/a", "remotes/origin/feat/a", "heads/archive/a", "heads/exp/a"]
        rows = "\n".join(f"refs/{ref} abc 2026-12-15" for ref in refs)
        groups = workflow.branch_groups(rows, {"refs/heads/feat/a", "refs/heads/archive/a"})
        self.assertEqual(sum(map(len, groups.values())), 4)
        self.assertEqual(len(groups["Trials and archives"]), 2)
        self.assertEqual(groups["Included in origin/dev"], ["2026-12-15 abc heads/feat/a"])

    @patch("tools.workflow.git", return_value="dev")
    def test_preflight_rejects_integration_checkout(self, git):
        with self.assertRaisesRegex(ValueError, "focused branch"):
            workflow.preflight("dev")

    def test_trial_changes_state_without_new_commit(self):
        args = dict(head="exp/list", base="dev", previous=DEV)
        workflow.check(DEV, draft=True, **args)
        with self.assertRaisesRegex(ValueError, "draft"):
            workflow.check(DEV, draft=False, **args)
        workflow.check(DEV, head="feat/search", base="dev", previous=DEV)

    def test_versions(self):
        workflow.check(props("0.19.0-beta.1302", 1302), previous=DEV)
        for text in [DEV + "versionCode=1301", props("0.19.0-dev.7", 1301),
                     props("0.19.0", 0), props("bad", 1302), MAIN, props("0.19.0", 1301)]:
            with self.subTest(text=text), self.assertRaises(ValueError):
                workflow.check(text, previous=DEV)

    def test_release(self):
        args = dict(base="main", previous=MAIN)
        workflow.check(NEXT, head="release/0.19.0", **args)
        for head, text in [("dev", NEXT), ("release/0.19.1", NEXT),
                           ("release/0.19.0", DEV), ("release/0.18.0", MAIN),
                           ("release/0.9.0", props("0.9.0", 1400))]:
            with self.subTest(head=head), self.assertRaises(ValueError):
                workflow.check(text, head=head, **args)

    def test_push(self):
        workflow.check(NEXT, ref="refs/tags/v0.19.0")
        workflow.check(DEV, ref="refs/tags/dev-nightly")
        workflow.check(DEV, ref="refs/heads/dev")
        for ref in ["refs/heads/main", "refs/tags/v0.19.0", "refs/tags/v0.19.0-dev.1301"]:
            with self.subTest(ref=ref), self.assertRaises(ValueError):
                workflow.check(DEV, ref=ref)
        with self.assertRaises(ValueError):
            workflow.check(NEXT, ref="refs/tags/v0.19.1")

    @patch.dict("os.environ", GITHUB_EVENT_NAME="pull_request", GITHUB_EVENT_PATH="event",
                GITHUB_REF="refs/pull/1/merge")
    @patch("tools.workflow.git", return_value=DEV)
    def test_ci_reads_pr_base_and_head(self, git):
        event = {"pull_request": {"base": {"ref": "dev", "sha": "abc"},
                                  "head": {"ref": "exp/demo"}, "draft": False}}
        with patch.object(workflow.Path, "read_text", side_effect=[json.dumps(event), DEV]):
            with self.assertRaisesRegex(ValueError, "draft"):
                workflow.ci()
        git.assert_called_once_with("show", "abc:version.properties")
