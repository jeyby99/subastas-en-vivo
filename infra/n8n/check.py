"""The steps of check.sh that call the workflow and read the e-mails and the runs. Only the standard library."""
import concurrent.futures
import copy
import http.cookiejar
import json
import os
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request
import uuid

HERE = pathlib.Path(__file__).parent
N8N = f"http://127.0.0.1:{os.environ.get('N8N_PORT')}"
MAILPIT = f"http://127.0.0.1:{os.environ.get('MAILPIT_PORT')}/api/v1"
TOKEN = os.environ.get("APP_N8N_WEBHOOK_TOKEN", "")
EXAMPLE = json.loads((HERE / "example-call.json").read_text(encoding="utf-8"))
DECLINE = json.loads((HERE / "example-decline.json").read_text(encoding="utf-8"))
LOST = {**EXAMPLE, "auctionId": "00000000-0000-4000-8000-000000000154"}
OWNER = {"email": "owner@example.com", "password": f"Aa1-{TOKEN}"}
for stream in (sys.stdout, sys.stderr):
    stream.reconfigure(encoding="utf-8")
browser = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def expect(what, got, expected):
    if got != expected:
        sys.exit(f"{what}: expected {expected!r}, got {got!r}")
    print(f"{what}: ok")


def request(url, body=None, method=None, headers=None):
    data = None if body is None else json.dumps(body).encode()
    call = urllib.request.Request(url, data, {"Content-Type": "application/json", **(headers or {})}, method=method)
    try:
        with browser.open(call, timeout=30) as answer:
            return answer.status, answer.read()
    except urllib.error.HTTPError as error:
        return error.code, error.read()


def close(call, token=TOKEN):
    """Calls the webhook as the API does, and gives the status of the answer."""
    return request(f"{N8N}/webhook/auction-closed", call, headers={"X-Webhook-Token": token} if token else {})[0]


def auction(**changes):
    return {**copy.deepcopy(EXAMPLE), "auctionId": str(uuid.uuid4()), **changes}


def without_bids():
    return auction(outcome="WITHOUT_BIDS", finalPrice=None, winner=None)


def emails(expected):
    """Waits for that number of e-mails, and a little more, in case there are too many. Empties the mailbox."""
    deadline = time.time() + 20
    while time.time() < deadline and json.loads(request(f"{MAILPIT}/messages")[1])["total"] < expected:
        time.sleep(0.2)
    time.sleep(2)
    found = [json.loads(request(f"{MAILPIT}/message/{message['ID']}")[1])
             for message in json.loads(request(f"{MAILPIT}/messages?limit=100")[1])["messages"]]
    request(f"{MAILPIT}/messages", method="DELETE")
    return sorted(([person["Address"] for person in message["To"]], message["Subject"],
                   message["Text"].replace("\r\n", "\n").strip()) for message in found)


def last_runs(number):
    """The result of the last runs, as the page of n8n shows them. The first time it creates the owner account."""
    names = {"firstName": "Local", "lastName": "Owner"}
    if request(f"{N8N}/rest/owner/setup", {**OWNER, **names})[0] != 200:
        request(f"{N8N}/rest/login", {"emailOrLdapLoginId": OWNER["email"], "password": OWNER["password"]})
    deadline = time.time() + 30
    while True:
        runs = json.loads(request(f"{N8N}/rest/executions?limit={number}")[1])["data"]["results"]
        results = [run["status"] for run in runs]
        if time.time() > deadline or not {"new", "running"} & set(results):
            return results
        time.sleep(0.5)


def check_file():
    """The exported workflow has no saved data, no token and no address of a person."""
    text = (HERE / "auction-closed.json").read_text(encoding="utf-8")
    workflow = json.loads(text)
    expect("The workflow has no saved data", [workflow.get("pinData") or {}, workflow.get("staticData")], [{}, None])
    expect("Its credentials are only names", [sorted(credential) for node in workflow["nodes"]
                                              for credential in node.get("credentials", {}).values()],
           [["id", "name"], ["id", "name"]])
    expect("Its only address is the sender", re.findall(r"[\w.+-]+@[\w.-]+", text), ["no-reply@example.com"])


def check_emails():
    expect("Without the token it answers 403", [close(auction(), None), close(auction(), "other")], [403, 403])
    expect("And it sends nothing", emails(0), [])

    expect("With the token it answers 200", close(EXAMPLE), 200)
    expect("With bids it writes to the seller and to the winner", emails(2), [
        (["ana@example.com"], "Tu subasta cerró",
         "Hola, Ana P.:\n\nTu subasta «Vintage camera» cerró el 28 de diciembre de 2026 a las 10:04.\n\n"
         "Precio final: $125,00\nGanador provisional: Carlos R.\n\n"
         "El resultado es provisional hasta que se confirme el pago. Puedes ver el estado en la aplicación.\n\n"
         "Subastas en Vivo"),
        (["carlos@example.com"], "Eres el ganador provisional de una subasta",
         "Hola, Carlos R.:\n\nTu puja fue la más alta en la subasta «Vintage camera», que cerró el 28 de diciembre"
         " de 2026 a las 10:04.\n\nPrecio final: $125,00\n\n"
         "El resultado es provisional hasta que se confirme tu pago. Puedes ver el estado en la aplicación.\n\n"
         "Subastas en Vivo")])
    close(EXAMPLE)
    expect("The same call again sends nothing", emails(0), [])

    close(without_bids())
    expect("Without bids it writes only to the seller", emails(1), [
        (["ana@example.com"], "Tu subasta cerró sin pujas",
         "Hola, Ana P.:\n\nTu subasta «Vintage camera» cerró el 28 de diciembre de 2026 a las 10:04 sin pujas, así "
         "que no hubo venta.\n\nSubastas en Vivo")])

    close(DECLINE)
    expect("With a declined charge it writes only to the winner", emails(1), [
        (["carlos@example.com"], "No pudimos cobrar tu compra",
         "Hola, Carlos R.:\n\nNo pudimos cobrar $125,00 por «Vintage camera».\n\n"
         "Puedes pagar con otra tarjeta hasta el 29 de diciembre de 2026 a las 10:04. Entra en la aplicación, abre "
         "«Mi cuenta» y cambia tu tarjeta.\n\n"
         "Mientras tanto no puedes pujar. Si no pagas a tiempo, la subasta se cierra sin venta. No hay "
         "penalización.\n\nSubastas en Vivo")])
    close(DECLINE)
    expect("The same declined charge again sends nothing", emails(0), [])
    close({**DECLINE, "attemptId": str(uuid.uuid4())})
    expect("Another card declined for the same auction sends its e-mail", len(emails(1)), 1)

    equal = auction()
    with concurrent.futures.ThreadPoolExecutor(20) as together:
        list(together.map(close, [equal] * 20))
    expect("20 equal calls at the same moment send one pair", len(emails(2)), 2)

    title = "<b>1</b> {{ $json.body.seller.email }} {{ 1 + 1 }} \"ñ\" 🎸"
    close(auction(title=title, finalPrice="999999.99"))
    texts = [text for _, _, text in emails(2)]
    expect("The title of a user is only text", [f"«{title}»" in text and "$999.999,99" in text for text in texts],
           [True, True])

    expect("n8n shows each run", last_runs(3), ["success"] * 3)
    close(auction(outcome="OTHER"))
    expect("An outcome that it does not know is a run with an error", last_runs(1), ["error"])


def check_mail_server_stopped():
    close(LOST)
    expect("With the mail server stopped the run shows the error", last_runs(1), ["error"])


def check_after_a_restart():
    """The start imports the workflow again, and n8n still remembers the calls that it saw."""
    close(EXAMPLE)
    close(LOST)
    expect("After a restart the calls that it saw send nothing", emails(0), [])
    close(auction())
    expect("And a new one sends its e-mails", len(emails(2)), 2)


if __name__ == "__main__":
    {"file": check_file, "e-mails": check_emails, "mail-server-stopped": check_mail_server_stopped,
     "after-a-restart": check_after_a_restart}[sys.argv[1]]()
