import re
from itertools import zip_longest

from .copy_templates import CONTEXT_CHAR_BUDGET, compact_json
from .schemas import PublishedKnowledge


def excerpts(document: PublishedKnowledge):
    index = 0
    for paragraph in re.split(r"\n+", document.body):
        paragraph = paragraph.strip()
        for start in range(0, len(paragraph), 280):
            index += 1
            yield {"article_id": document.article_id, "version": document.version, "chunk_index": index,
                   "title": document.title, "category": document.category, "channel": document.channel,
                   "text": paragraph[start:start + 280]}


def include_knowledge(context: dict, documents: list[PublishedKnowledge], category: str, channels: list[str]):
    eligible = [doc for doc in documents if doc.category == category and (not doc.channel or doc.channel in channels)]
    eligible.sort(key=lambda doc: doc.channel is None)
    selected = []
    base_length = len(compact_json(context))
    for group in zip_longest(*(excerpts(doc) for doc in eligible)):
        for item in group:
            if item is None:
                continue
            trial = selected + [item]
            size = len(compact_json({**context, "category_knowledge": trial}))
            if size <= min(CONTEXT_CHAR_BUDGET, base_length + 1200):
                selected.append(item)
                if len(selected) == 4:
                    context["category_knowledge"] = selected
                    return
    if selected:
        context["category_knowledge"] = selected
