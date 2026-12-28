"""Checks the staff route of the API with a real sign-in in Keycloak (GPW-146).

It starts compose.yaml with the profile staff, its own project name, ports and random passwords, so it does
not touch the stack that you are running. It needs Docker and never prints a token or a password:

    python3 -IB infra/keycloak/check_staff_route.py
"""
import json
import os
import re
import secrets
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
KEYCLOAK, API = "http://localhost:18180", "http://localhost:18081"
STAFF_ROUTE = "/api/admin/auctions"
# CI builds the image before, with its cache. On your computer the check builds it.
BUILD = "--no-build" if os.environ.get("API_IMAGE_READY") else "--build"

os.environ.update(
    KEYCLOAK_PORT="18180", API_PORT="18081", APP_STAFF_ISSUER=f"{KEYCLOAK}/realms/live-auctions",
    KEYCLOAK_ADMIN_PASSWORD=secrets.token_hex(16), KEYCLOAK_STAFF_PASSWORD=secrets.token_hex(16))


# The log as JSON with every field, as in QA and PROD. The text of the local stack shows only the message.
JSON_LOG = {"services": {"api": {"environment": {"LOGGING_STRUCTURED_FORMAT_CONSOLE": "logstash"}}}}
FILES = tempfile.TemporaryDirectory()
Path(FILES.name, "log.json").write_text(json.dumps(JSON_LOG))
COMPOSE = ["docker", "compose", "--env-file", os.devnull, "-p", "staff-route-check", "--profile", "staff",
           "-f", str(HERE.parent.parent / "compose.yaml"), "-f", str(Path(FILES.name, "log.json"))]


def compose(*args):
    done = subprocess.run([*COMPOSE, *args], capture_output=True, text=True)
    check(done.returncode == 0, f"docker compose {args[0]} failed: {done.stderr[-1500:]}")
    return done.stdout


def check(ok, text):
    if not ok:
        raise SystemExit(f"::error::{text}")


def call(method, path, token=None, body=None, **headers):
    """One request to the API. Returns the status and the JSON body."""
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(API + path, data, {"Content-Type": "application/json", **headers}, method=method)
    try:
        with urllib.request.urlopen(request, timeout=60) as answer:
            return answer.status, json.load(answer)
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read() or b"{}")


def expect(status, text, *request, **headers):
    answer, body = call(*request, **headers)
    check(answer == status, f"{text}: expected {status}, but it answered {answer}")
    print(f"{text}: {answer}")
    return body


def register(name):
    account = {"displayName": name, "email": f"{name.lower()}.{secrets.token_hex(4)}@example.test",
               "password": secrets.token_hex(16), "city": "Quito"}
    status, session = call("POST", "/api/auth/register", body=account)
    check(status == 201, f"{name} could not register: {status}")
    return account["email"], session["token"]


def staff_token():
    """Runs the checks of the sign-in, and then signs in once more to keep the token."""
    sys.argv[1:] = [KEYCLOAK]
    sys.path.insert(0, str(HERE))
    import check_sign_in as page
    _, location = page.sign_in(page.PASSWORD)
    code = page.parse_qs(page.urlsplit(location).query)["code"][0]
    status, answer = page.tokens(grant_type="authorization_code", code=code, redirect_uri=page.CALLBACK,
                                 code_verifier=page.verifier)
    check(status == 200, f"No token: {status}")
    return answer["access_token"]


def main():
    compose("up", BUILD, "--wait", "--wait-timeout", "240", "db", "api", "keycloak")
    seller_email, seller = register("Seller")
    buyer_email, buyer = register("Buyer")
    new_auction = {"title": "Vintage camera", "description": "Works fine", "category": "CAMERAS", "startingPrice": 100,
                   "closesAt": (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()}
    auction = expect(201, "A seller publishes an auction", "POST", "/api/auctions", seller, new_auction)
    staff = staff_token()

    listed = expect(200, "Criterion 2, the staff reads the auctions", "GET", STAFF_ROUTE, staff)
    row = next((each for each in listed if each["id"] == auction["id"]), {})
    check(row.get("sellerEmail") == seller_email, "The list must have the auction with the e-mail of its seller")
    print("Criterion 2, the auction has the e-mail of its seller: ok")

    bids, bid = f"/api/auctions/{auction['id']}/bids", {"amount": 100}
    expect(401, "Criterion 4, the staff publishes", "POST", "/api/auctions", staff, new_auction)
    expect(401, "Criterion 4, the staff bids", "POST", bids, staff, bid, **{"Idempotency-Key": "staff"})
    expect(201, "The same bid from a buyer", "POST", bids, buyer, bid, **{"Idempotency-Key": "buyer"})

    expect(401, "Criterion 3, a buyer opens the staff route", "GET", STAFF_ROUTE, buyer)
    time.sleep(2)  # Docker gets the log a moment later
    log = compose("logs", "--no-log-prefix", "api")
    denied = [line for line in log.splitlines() if "ACCESS_DENIED" in line]
    check(len(denied) == 1, f"Expected one ACCESS_DENIED line, but there are {len(denied)}")
    line = json.loads(denied[0])
    check((line["path"], str(line["status"])) == (STAFF_ROUTE, "401"), "The line is not the one of the staff route")
    check(buyer_email not in denied[0] and not re.search(r"\d+\.\d+\.\d+\.\d+", denied[0]), "The line has an e-mail or an IP")
    check(not any(token in log for token in (staff, buyer, seller)), "The log of the API has a token")
    print(f"Criterion 3, its only line in the log, without token, e-mail or IP: {denied[0]}")

    compose("stop", "keycloak")
    expect(200, "Keycloak stopped, the public catalogue", "GET", "/api/auctions")
    status, _ = call("GET", STAFF_ROUTE, staff)
    print(f"Keycloak stopped, the staff route while the API remembers the keys: {status}")
    compose("restart", "api")
    compose("up", "--no-build", "--wait", "--wait-timeout", "120", "api")
    expect(200, "Keycloak stopped and the API started again, the public catalogue", "GET", "/api/auctions")
    status, body = call("GET", STAFF_ROUTE, staff)
    check(status >= 400, f"Without the keys the staff route must stay closed, but it answered {status}")
    print(f"Keycloak stopped and the API started again, the staff route: {status}, with the fields {sorted(body)}")


try:
    main()
finally:
    subprocess.run([*COMPOSE, "down", "-v"], capture_output=True)
