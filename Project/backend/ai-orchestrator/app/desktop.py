"""Desktop product URLs and permitted interactive browser destinations."""
import re
from urllib.parse import parse_qs, urlsplit

PRODUCT_HOSTS = {"item.taobao.com", "detail.tmall.com", "detail.tmall.hk", "item.jd.com", "detail.1688.com"}
LOGIN_HOSTS = {"login.taobao.com", "login.tmall.com", "passport.jd.com", "safe.jd.com",
               "sec.taobao.com", "login.1688.com"}


def visible_site(url):
    parts = urlsplit(url)
    return (parts.scheme == "https" and parts.hostname in PRODUCT_HOSTS | LOGIN_HOSTS
            and not parts.path.lower().startswith(("/h5/", "/mobile/", "/m/")))


def product_url(url):
    parts = urlsplit(url)
    host = parts.hostname or ""
    if parts.username or parts.password or parts.scheme not in ("http", "https"):
        return url
    query = {k.lower(): v[0] for k, v in parse_qs(parts.query).items()}
    for domain, target in (("taobao.com", "item.taobao.com"), ("tmall.com", "detail.tmall.com"),
                           ("tmall.hk", "detail.tmall.hk"), ("jd.com", "item.jd.com")):
        if host != domain and not host.endswith("." + domain):
            continue
        value = next((query[key] for key in ("id", "itemid", "item_id", "sku", "skuid", "wareid")
                      if key in query and re.fullmatch(r"[0-9]{1,20}", query[key])), None)
        if domain == "jd.com":
            match = re.search(r"/([0-9]{1,20})\.html?$", parts.path)
            value = match[1] if match else value
            if value:
                return f"https://{target}/{value}.html"
        elif value:
            return f"https://{target}/item.htm?id={value}"
    return url


def pdd_mobile_site(url):
    parts = urlsplit(url)
    return (parts.scheme == "https" and parts.hostname == "mobile.yangkeduo.com"
            and not parts.username and not parts.password and parts.port in (None, 443))


def guard_window(context, page, allowed=visible_site):
    # Chromium pauses each Document request, including server-side redirects, before loading it.
    session = context.new_cdp_session(page)
    tree = session.send("Page.getFrameTree")
    main_frame = tree["frameTree"]["frame"]["id"]

    def check(event):
        args = {"requestId": event["requestId"]}
        if event["frameId"] == main_frame and not allowed(event["request"]["url"]):
            session.send("Fetch.failRequest", {**args, "errorReason": "BlockedByClient"})
        else:
            session.send("Fetch.continueRequest", args)

    session.on("Fetch.requestPaused", check)
    session.send("Fetch.enable", {"patterns": [{"resourceType": "Document"}]})
    # All interactive login steps belong in the guarded window.
    context.on("page", lambda popup: popup.close() if popup != page else None)
