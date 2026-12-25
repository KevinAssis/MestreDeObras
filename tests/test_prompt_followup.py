import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

import natural


class PromptFollowupTests(unittest.TestCase):
    request = "Faça uma parede de 5 blocos de largura por 3 de altura"

    def setUp(self):
        self.context = {"mode": "Creative", "default_origin": [3, 65, 2]}
        self.options = SimpleNamespace(model="test", gguf=None, threads=4, expression=None, translate_only=False,
                                       apply=False, overwrite=False)

    def test_wall_options_resume_without_model(self):
        with patch("natural.translate", return_value={"op": "box", "size": [5, 3, 1]}):
            question = natural.execute_request(self.request, self.context, self.options, Mock())
        self.assertEqual(question["choices"][0], {"id": "Rock_Stone", "label": "Pedra"})
        calls = Mock(side_effect=[
            [{"block": "Rock_Stone", "simple": True, "label": "Pedra"}],
            {"changed": 15, "can_apply": True},
        ])
        job = {"text": self.request, "context": self.context, "resume": question["resume"],
               "history": [{"question": question["question"], "answer": "Rock_Stone"}]}
        with patch("natural.translate", side_effect=AssertionError("choice must reuse the intent")):
            result = natural.execute_game_job(job, self.options, calls, {})
        self.assertEqual(result["operation"]["size"], [5, 3, 1])
        self.assertEqual(result["operation"]["at"], [3, 65, 2])
        self.assertEqual(result["operation"]["block"], "Rock_Stone")

    def test_block_ambiguity_returns_readable_structured_options(self):
        calls = Mock(return_value=[
            {"block": "Wood_Test_A", "simple": True, "label": "Tábuas claras"},
            {"block": "Wood_Test_B", "simple": True, "label": "Tábuas escuras"},
        ])
        result = natural.run_intent({"op": "place", "block": "Test"}, False, world=calls)
        self.assertEqual([entry["label"] for entry in result["choices"]], ["Tábuas claras", "Tábuas escuras"])
        self.assertEqual(result["resume"]["field"], "block")

    def test_any_block_looks_for_affordable_material_in_adventure(self):
        attempted = []

        def world(name, params):
            self.assertEqual(name, "plan")
            attempted.append(params["block"])
            if len(attempted) == 1:
                return {"can_apply": False, "reason": "missing_materials"}
            return {"can_apply": True, "reason": "ready", "plan_id": "available"}

        job = {"text": self.request, "context": {**self.context, "mode": "Adventure"},
               "resume": {"intent": {"op": "box", "size": [5, 3, 1]}, "field": "block"},
               "history": [{"question": "Qual bloco?", "answer": "qualquer um"}]}
        with patch("natural.translate", side_effect=AssertionError("delegation must reuse the intent")):
            result = natural.execute_game_job(job, self.options, world, {})
        self.assertEqual(len(set(attempted)), 2)
        self.assertEqual(result["operation"]["block"], attempted[1])
        self.assertEqual(result["preview"]["plan_id"], "available")

    def test_delegation_applies_to_original_request(self):
        with patch("natural.translate", return_value={"op": "box", "size": [5, 3, 1], "block": "seleção"}):
            result = natural.execute_request(self.request + " e escolha qualquer bloco", self.context, self.options,
                                             Mock(return_value={"can_apply": True}))
        self.assertIn(result["operation"]["block"], dict(natural.DEFAULT_CHOICES))
        self.assertNotIn("execution", result)

    def test_wall_without_dimensions_does_not_plan_invented_wall(self):
        with patch("natural.translate", return_value={"op": "box", "size": [10, 10, 1], "block": "madeira"}):
            question = natural.execute_request("Faça uma parede", self.context, self.options, Mock())
        self.assertEqual(question["resume"]["field"], "wall_size")
        job = {"text": "Faça uma parede", "context": self.context, "resume": question["resume"],
               "history": [{"question": question["question"], "answer": "8 por 4"}]}
        with patch("natural.translate", side_effect=AssertionError("dimensions must reuse the intent")):
            next_question = natural.execute_game_job(job, self.options, Mock(), {})
        self.assertEqual(next_question["resume"]["intent"]["size"], [8, 4, 1])
        self.assertEqual(next_question["resume"]["field"], "block")


if __name__ == "__main__":
    unittest.main()
