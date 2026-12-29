"""Signs in with the test account like a browser: authorization code with PKCE (GPW-146). See check.sh."""
import base64
import hashlib
import html
import http.client
import json
import os
import re
import secrets
import sys
from urllib.parse import parse_qs, urlencode, urlsplit

BASE = urlsplit(sys.argv[1])
REALM = f"{sys.argv[1]}/realms/live-auctions"
CLIENT = "live-auctions-staff"
CALLBACK = "https://oauth.pstmn.io/v1/callback"  # Postman; nobody calls it here
USER, PASSWORD = "staff", os.environ["KEYCLOAK_STAFF_PASSWORD"]


def request(method, url, form=None, cookies=None):
    """One request without following redirects. Returns the status, the headers and the body."""
    parts = urlsplit(url)
    if (parts.hostname, parts.port) != (BASE.hostname, BASE.port):
        raise SystemExit(f"Unexpected address: {parts.netloc}")
    headers = {"Content-Type": "application/x-www-form-urlencoded"} if form else {}
    if cookies:
        headers["Cookie"] = "; ".join(f"{name}={value}" for name, value in cookies.items())
    connection = http.client.HTTPConnection(parts.hostname, parts.port, timeout=30)
    connection.request(method, f"{parts.path}?{parts.query}", urlencode(form) if form else None, headers)
    answer = connection.getresponse()
    if cookies is not None:
        for line in answer.headers.get_all("Set-Cookie") or []:
            name, value = line.split(";")[0].split("=", 1)
            cookies[name] = value
    return answer.status, answer.headers, answer.read().decode()


def check(ok, text):
    if not ok:
        raise SystemExit(f"::error::{text}")


def authorization(**changes):
    query = {"client_id": CLIENT, "response_type": "code", "scope": "openid", "redirect_uri": CALLBACK} | changes
    return f"{endpoints['authorization_endpoint']}?{urlencode(query)}"


def tokens(**form):
    status, _, body = request("POST", endpoints["token_endpoint"], {"client_id": CLIENT} | form)
    return status, json.loads(body)


def claims(token):
    part = token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))


endpoints = json.loads(request("GET", f"{REALM}/.well-known/openid-configuration")[2])
check(endpoints["issuer"] == REALM, f"The issuer is {endpoints['issuer']}")

verifier = secrets.token_urlsafe(48)
challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
pkce = {"code_challenge": challenge, "code_challenge_method": "S256"}


def sign_in(password):
    """Opens the sign-in page and sends the form. Returns the status and the address of the redirect."""
    cookies = {}
    status, _, page = request("GET", authorization(**pkce), cookies=cookies)
    form = re.search(r'<form[^>]*action="([^"]+)"', page)
    check(status == 200 and form, f"No sign-in page: {status}")
    status, headers, _ = request("POST", html.unescape(form[1]), {"username": USER, "password": password}, cookies)
    return status, headers.get("Location", "")


status, location = sign_in("not-the-password")
check(status == 200 and not location, "A wrong password must show the form again")
status, location = sign_in(PASSWORD)
check(status == 302 and location.startswith(f"{CALLBACK}?"), f"The sign-in answered {status} {location.split('?')[0]}")
code = parse_qs(urlsplit(location).query)["code"][0]
status, answer = tokens(grant_type="authorization_code", code=code, redirect_uri=CALLBACK, code_verifier=verifier)
check(status == 200, f"No token: {status} {answer.get('error')}")
token = claims(answer["access_token"])
check(token["iss"] == REALM, f"The token is from {token['iss']}")
check("live-auctions-api" in [token["aud"]] + list(token["aud"]), f"The token is for {token['aud']}")
check("ADMIN" in token["realm_access"]["roles"], f"The roles are {token['realm_access']['roles']}")
check(token["exp"] - token["iat"] == 300, "The token must last 5 minutes")
print("The test account signs in as ADMIN, for our API and for 5 minutes: ok")

status, answer = tokens(grant_type="password", username=USER, password=PASSWORD, scope="openid")
check(status in (400, 401), "The password must be typed only in the page of Keycloak")
status, headers, _ = request("GET", authorization())
check("code_challenge" in headers.get("Location", ""), "A sign-in without PKCE must be refused")
status, _, _ = request("GET", authorization(redirect_uri="https://example.com/", **pkce))
check(status == 400, "The code must never go to another address")
print("Refuses the password grant, a sign-in without PKCE and another address: ok")
