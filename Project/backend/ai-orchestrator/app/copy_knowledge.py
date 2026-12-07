"""
文件职责：把已发布的类别知识文档截取成片段，注入文案生成的模型上下文。
主要内容：excerpts 将 PublishedKnowledge 正文按 280 字分段产出引用条目；include_knowledge 按类别与渠道筛选文档、轮流截取各文档片段，在上下文预算（CONTEXT_CHAR_BUDGET 与基础长度 +1200）内最多放入 4 条，写入 context["category_knowledge"]。
"""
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


def include_knowledge(context: dict, documents: list[PublishedKnowledge], categories: set[str], channels: list[str]):
    eligible = [doc for doc in documents if doc.category.casefold() in categories and (not doc.channel or doc.channel in channels)]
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
