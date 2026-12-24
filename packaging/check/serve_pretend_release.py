"""Pretends to be GitHub with one newer release, so an installed ServerCraft can really
update itself in the checks. Answers only this computer.

    python3 serve_pretend_release.py <installer file> <port>

Start ServerCraft with SERVERCRAFT_UPDATE_TEST_SERVER=http://127.0.0.1:<port>.
The version comes from the file name: ServerCraft-<version>-<platform>.<type>.
"""

import hashlib
import json
import pathlib
import shutil
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

REPOSITORY = "LRobles917/ServerCraft"


def create_release_description(installer_file: pathlib.Path) -> dict:
    """The parts of GitHub's "latest release" answer that ServerCraft reads."""
    with installer_file.open("rb") as installer:
        sha256 = hashlib.file_digest(installer, "sha256").hexdigest()
    return {
        "tag_name": "v" + installer_file.name.split("-")[1],
        "draft": False,
        "prerelease": False,
        "assets": [{
            "name": installer_file.name,
            "size": installer_file.stat().st_size,
            "digest": "sha256:" + sha256,
        }],
    }


def create_request_handler(installer_file: pathlib.Path) -> type[BaseHTTPRequestHandler]:
    release = create_release_description(installer_file)
    release_path = f"/repos/{REPOSITORY}/releases/latest"
    download_path = f"/{REPOSITORY}/releases/download/{release['tag_name']}/{installer_file.name}"

    class PretendGitHubHandler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            if self.path == release_path:
                body = json.dumps(release).encode()
                self.send_response(200)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            elif self.path == download_path:
                self.send_response(200)
                self.send_header("Content-Length", str(installer_file.stat().st_size))
                self.end_headers()
                with installer_file.open("rb") as installer:
                    shutil.copyfileobj(installer, self.wfile)
            else:
                self.send_error(404)

    return PretendGitHubHandler


if __name__ == "__main__":
    ThreadingHTTPServer(
        ("127.0.0.1", int(sys.argv[2])),
        create_request_handler(pathlib.Path(sys.argv[1]).resolve())).serve_forever()
