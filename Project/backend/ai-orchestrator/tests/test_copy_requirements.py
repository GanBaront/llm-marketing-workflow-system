import unittest

from pydantic import ValidationError

from app.schemas import CopyGenerationRequest


class CopyRequirementsTest(unittest.TestCase):
    def test_copy_requirements_limit(self):
        fields = dict(task_id="test", product={"id": "p", "name": "商品"}, copy_tone="PROFESSIONAL")
        request = CopyGenerationRequest(**fields, requirements="文" * 2000)
        self.assertEqual(len(request.requirements), 2000)
        with self.assertRaises(ValidationError):
            CopyGenerationRequest(**fields, requirements="文" * 2001)
