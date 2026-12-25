import unittest

import type_mutations


class TypeMutationListTest(unittest.TestCase):
    def test_every_built_in_type_has_a_list_of_changes(self):
        sources = type_mutations.types()
        self.assertTrue(sources)
        for name, source in sources.items():
            with self.subTest(name):
                self.assertTrue(list(type_mutations.changes(source)))


if __name__ == "__main__":
    unittest.main()
