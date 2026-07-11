import unittest

from baostock_bootstrap import is_main_board, valid_bar


class BaoStockBootstrapTest(unittest.TestCase):
    def test_main_board_filter(self):
        self.assertTrue(is_main_board("sh.600519"))
        self.assertTrue(is_main_board("sz.000001"))
        self.assertFalse(is_main_board("sh.688001"))
        self.assertFalse(is_main_board("sz.300001"))

    def test_bar_validation(self):
        row = {"open": "10", "high": "11", "low": "9", "close": "10.5",
               "volume": "100", "amount": "1000", "turn": "2.5"}
        self.assertTrue(valid_bar(row))
        self.assertFalse(valid_bar({**row, "high": "9.5"}))
        self.assertFalse(valid_bar({**row, "volume": "-1"}))


if __name__ == "__main__":
    unittest.main()
