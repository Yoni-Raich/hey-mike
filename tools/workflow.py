"""Read-only development checks. Run from the repository root."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys

VERSION = r"[0-9]+\.[0-9]+\.[0-9]+"


def version(text):
    fields = {}
    for line in text.splitlines():
        if not line.strip() or line.lstrip().startswith(("#", "!")):
            continue
        key, sep, value = line.partition("=")
        if not sep or key in fields or key != key.strip():
            raise ValueError("Use one key=value line per version property")
        fields[key] = value
    name = fields.get("versionName", "")
    code = fields.get("versionCode", "")
    match = re.fullmatch(rf"({VERSION})(?:-(dev|beta)\.([0-9]+))?", name)
    if not match or not re.fullmatch(r"[1-9][0-9]*", code):
        raise ValueError("Expected X.Y.Z, X.Y.Z-dev.N or X.Y.Z-beta.N and a positive code")
    if match[3] and match[3] != code:
        raise ValueError("Preview suffix must equal versionCode")
    return name, int(code)


def check(text, head="", base="", draft=False, ref="", previous=None):
    name, code = version(text)
    if head.startswith("exp/") and not draft:
        raise ValueError("Keep experiments in draft. Move accepted work to a feature branch.")
    if base == "main":
        if not re.fullmatch(VERSION, name) or head != "release/" + name:
            raise ValueError("Target main from release/X.Y.Z with matching stable versionName")
    if ref == "refs/heads/main" and not re.fullmatch(VERSION, name):
        raise ValueError("main needs a stable versionName")
    if re.match(r"refs/tags/v[0-9]", ref):
        if not re.fullmatch(VERSION, name) or ref != "refs/tags/v" + name:
            raise ValueError("Version tag must match the stable versionName")
    if previous is not None:
        old_name, old_code = version(previous)
        if code < old_code or (name != old_name and code == old_code):
            raise ValueError("Do not lower versionCode. Increase it when changing versionName.")
        if base == "main" and (code <= old_code or
                               tuple(map(int, name.split("."))) <= tuple(map(int, old_name.split(".")))):
            raise ValueError("A release must advance both versions on main")
    return name, code


def git(*args):
    return subprocess.check_output(["git", *args], text=True, encoding="utf-8").strip()


def ci():
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
    args = {}
    if os.environ["GITHUB_EVENT_NAME"] == "pull_request":
        pr = event["pull_request"]
        args = dict(head=pr["head"]["ref"], base=pr["base"]["ref"], draft=pr["draft"],
                    previous=git("show", pr["base"]["sha"] + ":version.properties"))
    print("Workflow OK", *check(Path("version.properties").read_text(),
                                ref=os.environ["GITHUB_REF"], **args))


def branch_groups(rows, merged):
    groups = {}
    for row in rows.splitlines():
        ref, sha, date = row.split()
        branch = re.sub(r"^refs/(heads|remotes/origin)/", "", ref)
        if branch in ("main", "dev", "HEAD"):
            continue
        group = "Included in origin/dev" if ref in merged else "Review separately (may include squash)"
        if branch.startswith(("exp/", "archive/")):
            group = "Trials and archives"
        groups.setdefault(group, []).append(f"{date} {sha} {ref.removeprefix('refs/')}")
    return groups


def audit():
    print(git("status", "-sb"), flush=True)
    print("Local snapshot of origin/dev:", git("rev-parse", "--short", "origin/dev"))
    refs = ("refs/heads", "refs/remotes/origin")
    merged = set(git("for-each-ref", "--merged=origin/dev", "--format=%(refname)", *refs).splitlines())
    rows = git("for-each-ref", "--format=%(refname) %(objectname:short) %(committerdate:short)", *refs)
    for label, entries in sorted(branch_groups(rows, merged).items()):
        print(f"\n{label} ({len(entries)})", *entries, sep="\n", flush=True)
    if os.name == "nt":
        subprocess.run(["powershell.exe", "-NoProfile", "-File",
                        ".agents/skills/worktree-lifecycle/scripts/worktree.ps1", "status"], check=True)
    else:
        print(git("worktree", "list"))
        print("Run worktree.ps1 status on Windows for build buckets.")


def preflight(base):
    head = git("branch", "--show-current")
    if not head or head in ("dev", "main"):
        raise ValueError("Use a focused branch for a proposed change")
    target = "origin/" + base
    previous = git("show", target + ":version.properties")
    draft = head.startswith("exp/")
    check(Path("version.properties").read_text(), head, base, draft, previous=previous)
    start = git("merge-base", "HEAD", target)
    subprocess.run(["git", "diff", "--check", start], check=True)
    print("Draft only" if draft else "Version and diff checks passed", head, "->", target)
    print(git("diff", "--name-status", start))
    untracked = git("ls-files", "--others", "--exclude-standard")
    if untracked:
        print("Untracked files outside the diff:", untracked, sep="\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=["ci", "audit", "preflight"])
    parser.add_argument("--base", choices=["dev", "main"], default="dev")
    args = parser.parse_args()
    try:
        if args.mode == "ci":
            ci()
        elif args.mode == "preflight":
            preflight(args.base)
        else:
            audit()
    except (ValueError, subprocess.CalledProcessError, OSError) as exc:
        sys.exit(str(exc))
