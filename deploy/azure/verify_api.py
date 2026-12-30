#!/usr/bin/env python3
"""Owner-only acceptance of existing HTTP API. Credentials remain in process memory."""
import argparse
import getpass
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

ORIGIN = "https://anshhgottacode.github.io"
SHA = "276880edef4c3d1029865d19d6d28e982b9d4d01"
BUNDLE = {"repository": "spring-petclinic", "mode": "hybrid", "maxRetries": 3}
EXTERNAL = {"repositoryType": "external", "repositoryUrl": "https://github.com/spring-projects/spring-petclinic",
            "commitSha": SHA, "mode": "openrewrite-only", "maxRetries": 0}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def safe_base(value):
    parsed = urllib.parse.urlsplit(value)
    require(parsed.path == "/api" and not (parsed.username or parsed.password or parsed.query or parsed.fragment),
            "Use the exact trusted /api URL")
    require((parsed.scheme == "http" and parsed.netloc == "127.0.0.1:8080") or
            (parsed.scheme == "https" and re.fullmatch(r"[a-z0-9-]+\.centralindia\.cloudapp\.azure\.com", parsed.netloc)),
            "Use approved Azure HTTPS DNS name or exact loopback address")
    return value


class API:
    def __init__(self, base):
        self.base = safe_base(base)
        # Disable redirects and environmental proxies for administrator credentials.
        self.opener = urllib.request.build_opener(NoRedirect(), urllib.request.ProxyHandler({}))

    def request(self, path, key=None, body=None, expected=200, method=None, headers=None, limit=220 * 1024 * 1024):
        h = dict(headers or {})
        if key:
            h["Authorization"] = "Bearer " + key
        if body is not None:
            h["Content-Type"] = "application/json"
        req = urllib.request.Request(self.base + path, data=None if body is None else json.dumps(body).encode(),
                                     headers=h, method=method or ("POST" if body is not None else "GET"))
        try:
            with self.opener.open(req, timeout=30) as response:
                code = response.status
                data = response.read(limit + 1)
                headers = response.headers
        except urllib.error.HTTPError as error:
            code = error.code
            data = b""
            headers = error.headers
            error.close()
        require(code == expected, f"{req.method} {path}: expected HTTP {expected}, got {code}")
        require(len(data) <= limit, "Response size limit exceeded")
        return data, headers

    def json(self, *args, **kwargs):
        data, _ = self.request(*args, **kwargs)
        return json.loads(data) if data else None


def verify_hashes(source, manifest, root):
    with zipfile.ZipFile(io.BytesIO(source)) as archive:
        require(archive.testzip() is None, "Source ZIP CRC failed")
        names = archive.namelist()
        require(len(names) == len(set(names)), "Duplicate ZIP path")
        for name in names:
            require(not name.startswith("/") and "\\" not in name and ".." not in name.split("/") and
                    ".git" not in name.split("/") and "target" not in name.split("/"), "Unexpected archive path")
        pom = archive.read("pom.xml").decode()
        require("<java.version>21</java.version>" in pom and re.search(
            r"<artifactId>spring-boot-starter-parent</artifactId>\s*<version>3\.4\.[^<]+</version>", pom),
            "Unexpected migrated Java/Boot version")
        count = 0
        for line in manifest.decode().splitlines()[1:]:
            kind, name, prior, after = line.split("\t")
            require(kind in {"ADDED", "MODIFIED", "DELETED"}, "Unknown manifest operation")
            if kind != "DELETED":
                require(hashlib.sha256(archive.read(name)).hexdigest() == after, f"Output hash mismatch: {name}")
            else:
                require(name not in names and after == "-", f"Deleted file still present: {name}")
            if kind != "ADDED":
                original = subprocess.check_output(
                    ["git", "show", "1e100ef:benchmark-repos/spring-petclinic/" + name], cwd=root)
                require(hashlib.sha256(original).hexdigest() == prior, f"Original hash mismatch: {name}")
            else:
                require(prior == "-", "Unexpected original hash for added file")
            count += 1
        require(count > 0, "Empty manifest")
        print(f"Verified ZIP CRC, Java/Boot versions and {count} changed-file hashes (both sides where present).")


def run_job(api, owner, issuer, request, out, name, root):
    grant = api.json("/admin/grants", issuer, request, expected=201)
    wrong = dict(request, maxRetries=1 if request["maxRetries"] == 0 else 0)
    api.request("/jobs", grant["token"], wrong, expected=403)
    started = api.json("/jobs", grant["token"], request, expected=202)
    job_id = started["job"]["id"]
    read_key = started["readToken"]
    api.request("/jobs", grant["token"], request, expected=401)
    path = "/jobs/" + job_id
    api.request(path, expected=401)
    api.request(path, owner, expected=401)
    api.request(path, grant["token"], expected=401)
    deadline = time.monotonic() + 47 * 60
    last = None
    distinct = False
    while True:
        snapshot = api.json(path, read_key)
        progress = (snapshot["status"], snapshot["stage"], len(snapshot["logs"]))
        if progress != last:
            print(name, "status/stage/log-lines:", progress, flush=True)
            distinct = distinct or (last is not None)
            last = progress
        if snapshot["status"] not in ("QUEUED", "RUNNING"):
            break
        require(time.monotonic() < deadline, "Job exceeded acceptance deadline")
        time.sleep(2)
    (out / f"{name}-logs.txt").write_text("\n".join(snapshot["logs"]), encoding="utf-8")
    require(distinct, "No observable live status/log transition")
    require(snapshot["status"] == "COMPLETED", f"{name} did not complete; inspect saved logs")
    require(snapshot["reportAvailable"] and any("41/41" in line for line in snapshot["logs"]),
            "Expected actual PetClinic test evidence")
    report, headers = api.request(path + "/report", read_key)
    require(report and "attachment" in headers.get("Content-Disposition", ""), "Missing report")
    api.request(path + "/report", grant["token"], expected=401)
    (out / f"{name}-report.html").write_bytes(report)
    if name == "external":
        require(snapshot["sourceAvailable"] and snapshot["changesAvailable"], "Missing external artifacts")
        for kind in ("source", "changes"):
            api.request(path + "/artifacts/" + kind, owner, expected=401)
        source, _ = api.request(path + "/artifacts/source", read_key)
        changes, _ = api.request(path + "/artifacts/changes", read_key)
        (out / "migrated-source.zip").write_bytes(source)
        (out / "changes.txt").write_bytes(changes)
        verify_hashes(source, changes, root)
    print(f"{name} completed; authenticated download checks passed.")
    return job_id, read_key


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", required=True)
    parser.add_argument("--mode", choices=("auth", "both"), default="auth")
    parser.add_argument("--out", type=Path, default=Path("azure-acceptance"))
    args = parser.parse_args()
    api = API(args.base)
    owner = getpass.getpass("Owner administrator key: ")
    partner = getpass.getpass("Co-admin administrator key: ")
    require(re.fullmatch("[a-f0-9]{64}", owner) and re.fullmatch("[a-f0-9]{64}", partner) and owner != partner,
            "Distinct owner and co-admin keys required")
    api.request("/admin/state", expected=401)
    require(api.json("/admin/state", owner)["role"] == "OWNER", "Invalid owner")
    require(api.json("/admin/state", partner)["role"] == "CO_ADMIN", "Invalid partner")
    require(not api.json("/admin/state", owner)["executionEnabled"], "Close existing admission first")
    _, headers = api.request("/jobs", method="OPTIONS", headers={"Origin": ORIGIN,
        "Access-Control-Request-Method": "POST", "Access-Control-Request-Headers": "Authorization,Content-Type"})
    require(headers.get("Access-Control-Allow-Origin") == ORIGIN, "Pages CORS failed")
    api.request("/jobs", method="OPTIONS", expected=403, headers={"Origin": "https://invalid.example",
        "Access-Control-Request-Method": "POST"})
    if args.mode == "both":
        require(api.json("/health")["externalReady"], "Fresh accepted external worker is not enabled")
        os.umask(0o077)
        args.out.mkdir(parents=True, exist_ok=False)
    try:
        api.request("/admin/window", partner, {"minutes": 120, "maxRuns": 2}, expected=403)
        api.json("/admin/window", owner, {"minutes": 120, "maxRuns": 2})
        api.request("/admin/grants", partner, BUNDLE, expected=403)
        api.json("/admin/delegation", owner, {"minutes": 90, "maxRuns": 1})
        revoked = api.json("/admin/grants", partner, BUNDLE, expected=201)
        api.request("/admin/grants/" + revoked["grantId"] + "/revoke", partner, {}, expected=204)
        api.request("/jobs", revoked["token"], BUNDLE, expected=401)
        api.request("/admin/grants", owner, dict(EXTERNAL, mode="hybrid"), expected=400)
        print("Owner-only window, delegated allowance, revoked grant, CORS and external hybrid denial verified.")
        if args.mode == "both":
            root = Path(__file__).resolve().parents[2]
            old_id, old_key = run_job(api, owner, partner, BUNDLE, args.out, "bundled", root)
            api.request("/admin/grants", partner, BUNDLE, expected=403)
            new_id, new_key = run_job(api, owner, owner, EXTERNAL, args.out, "external", root)
            api.request("/jobs/" + new_id, old_key, expected=401)
            api.request("/jobs/" + old_id, new_key, expected=401)
            require(api.json("/admin/state", owner)["remainingRuns"] == 0, "Quota accounting mismatch")
        api.json("/admin/delegation/revoke", owner, {})
    finally:
        api.json("/admin/disable", owner, {})
    require(not api.json("/admin/state", owner)["executionEnabled"], "Kill switch failed")
    print("ACCEPTANCE PASSED; admission closed. VM is still running; deallocate when finished.")


if __name__ == "__main__":
    main()
