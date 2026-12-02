"""Select merchant gallery fields belonging to the requested Pinduoduo goods record."""
from urllib.parse import urlsplit


def is_pdd(url: str) -> bool:
    host = urlsplit(url).hostname or ""
    return any(host == domain or host.endswith("." + domain)
               for domain in ("yangkeduo.com", "pinduoduo.com"))


MAIN_FIELDS = ("topgallery", "goodsgallery", "gallery", "galleryurls", "slidegallery",
               "mainimages", "hdthumburl", "thumburl")
DETAIL_FIELDS = ("detailgallery", "detailimages", "detailimg", "detailpics", "detailgalleryurls")
IMAGE_FIELDS = ("url", "imgurl", "imageurl", "picurl", "src", "image", "img")


def picture_urls(value):
    if isinstance(value, str):
        if value.startswith(("https://", "http://", "//")):
            yield value
    elif isinstance(value, list):
        for entry in value:
            yield from picture_urls(entry)
    elif isinstance(value, dict):
        fields = {k.lower().replace("_", ""): v for k, v in value.items()}
        for key in IMAGE_FIELDS:
            if key in fields:
                yield from picture_urls(fields[key])
                break


def gallery_urls(value, ids):
    if isinstance(value, list):
        for entry in value:
            yield from gallery_urls(entry, ids)
    elif isinstance(value, dict):
        fields = {k.lower().replace("_", ""): v for k, v in value.items()}
        if "goodsid" in fields:
            if str(fields["goodsid"]) in ids:
                for key in MAIN_FIELDS + DETAIL_FIELDS:
                    yield from picture_urls(fields.get(key))
            return
        for child in value.values():
            yield from gallery_urls(child, ids)
