"""Fails if the libraries in gradle.lockfile have a known vulnerability that the previous release does not have.

Usage: release_check.py [tag being released]
Both lists are scanned now, so a problem that was only just discovered in an unchanged library does not count as new.
"""
import json
import os
import pathlib
import subprocess
import sys

LOCKFILE = "gradle.lockfile"
SCANNER = "ghcr.io/google/osv-scanner-action:v2.8.1@sha256:126ac5c936e5bb0180f012faec3e6916e57fcf505dc333c6b5024fa9f7c19de9"


def output(*command):
    return subprocess.run(command, check=True, stdout=subprocess.PIPE, text=True).stdout


def previous_release(tag):
    releases = json.loads(output("gh", "release", "list", "--exclude-drafts", "--exclude-pre-releases",
                                 "--json", "tagName"))
    return next((r["tagName"] for r in releases if r["tagName"] != tag), None)


def scan(lockfile):
    """Returns {(package, vulnerability ID): description}."""
    # Runs the scanner itself, because the image's own start script reports success when it finds no packages
    result = subprocess.run(["docker", "run", "--rm", "--entrypoint", "/root/osv-scanner",
                             "-v", f"{os.getcwd()}:/src", "-w", "/src", SCANNER,
                             "--format=json", f"--lockfile=gradle.lockfile:{lockfile}"],
                            stdout=subprocess.PIPE, text=True)
    # 0 is clean and 1 is vulnerable. Anything else means that the scan did not work, which must not pass as clean.
    if result.returncode not in (0, 1):
        sys.exit(f"::error::Could not scan {lockfile} (exit code {result.returncode}). Run this job again.")
    return {(p["package"]["name"], v["id"]):
            f'{p["package"]["name"]} {p["package"]["version"]}: {v["id"]} {v.get("summary", "")}'
            for source in json.loads(result.stdout)["results"]
            for p in source["packages"]
            for v in p.get("vulnerabilities", [])}


def main():
    release = previous_release(sys.argv[1] if len(sys.argv) > 1 else None)
    before = {}
    if release and output("git", "ls-tree", "--name-only", release, LOCKFILE).strip():
        old = pathlib.Path("build/previous-release", LOCKFILE)
        old.parent.mkdir(parents=True, exist_ok=True)
        old.write_text(output("git", "show", f"{release}:{LOCKFILE}"))
        before = scan(old.as_posix())
        print(f"Compared with {release}")
    else:
        print("The previous release has no list of libraries, so every vulnerability counts as new")

    after = scan(LOCKFILE)
    new = after.keys() - before.keys()
    for key, description in sorted(after.items()):
        print(f"::error::New: {description}" if key in new else f"::warning::Already in {release}: {description}")
    if new:
        sys.exit(1)
    print("No new vulnerabilities")


if __name__ == "__main__":
    main()
