"""Classify product photos by their gallery fields or HTML section, in page order."""
import re
from html.parser import HTMLParser
from urllib.parse import urljoin

from .pdd_gallery import DETAIL_FIELDS, MAIN_FIELDS, picture_urls

MAIN = re.compile(r"picgallery|maingallery|mainpic|mainimage|thumbnaillist|thumbgallery|tb-booth|tb-thumb|item-gallery|previewwrap|spec-list|spec-n1|auctionimages|product-gallery", re.I)
DETAIL = re.compile(r"detaildesc|descv8|desccontent|desccontainer|detail-content-wrap|detailinfo-wrap|descriptioncontent|itemdesc|product-detail-content|graphicdetail|graphic-detail|detail-content|richtext|^description$", re.I)
SKIP = re.compile(r"recommend|related|similar|review|comment|advert|shopsuggest|skuitem|sku-item|ratecontent|guess", re.I)
VOID = set("area base br col embed hr img input link meta param source track wbr".split())


def groups():
    return {"MAIN": [], "DETAIL": []}


class Sections(HTMLParser):
    def __init__(self, base, initial=None):
        super().__init__()
        self.base = base
        self.initial = initial
        self.stack = []
        self.images = groups()

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        role = self.stack[-1][1] if self.stack else self.initial
        markers = [attrs.get(k) or "" for k in ("class", "id", "data-module", "data-testid")]
        if role == "skip" or any(SKIP.search(m) for m in markers):
            role = "skip"
        elif any(DETAIL.search(m) for m in markers):
            role = "DETAIL"
        elif any(MAIN.search(m) for m in markers):
            role = "MAIN"
        if tag == "meta" and attrs.get("property") == "og:image":
            self.add("MAIN", attrs.get("content"))
        if tag == "img" and role in self.images:
            self.add(role, next((attrs[k] for k in ("data-ks-lazyload", "data-lazyload", "data-src", "data-lazy-src", "src") if attrs.get(k)), None))
        if tag not in VOID:
            self.stack.append((tag, role))

    def add(self, role, url):
        if url:
            link = urljoin(self.base, url)
            if link.startswith(("https://", "http://")):
                self.images[role].append(link)

    def handle_endtag(self, tag):
        for i in range(len(self.stack) - 1, -1, -1):
            if self.stack[i][0] == tag:
                del self.stack[i:]
                break


def collect(payload, ids, result, owned=False, item=False):
    if isinstance(payload, list):
        for obj in payload:
            collect(obj, ids, result, owned, item)
    if not isinstance(payload, dict):
        return
    fields = {key.lower().replace("_", ""): val for key, val in payload.items()}
    identifier = next((fields[key] for key in ("goodsid", "itemid", "itemnumid") if key in fields), None)
    if identifier is not None:
        owned = str(identifier) in ids
        if not owned:
            return
    for key, val in fields.items():
        if SKIP.search(key):
            continue
        if owned and (key in MAIN_FIELDS + ("auctionimages",) or (item and key == "images")):
            result["MAIN"].extend(picture_urls(val))
        elif owned and key in DETAIL_FIELDS:
            result["DETAIL"].extend(picture_urls(val))
        else:
            collect(val, ids, result, owned, key in ("item", "goods"))
