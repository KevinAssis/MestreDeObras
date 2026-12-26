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

    def test_window_request_uses_original_aim_without_model(self):
        context = {**self.context, "target": {"position": [10, 66, 2], "face": "-Z"}}
        world = Mock(return_value={"can_apply": True})
        with patch("natural.translate", side_effect=AssertionError("explicit window must bypass the model")):
            result = natural.execute_request("Abra uma janela nesta parede", context, self.options, world)
        self.assertEqual(result["operation"], {
            "op": "wall_opening", "expected_anchor": [10, 66, 2], "expected_face": "-Z",
        })
        world.assert_called_once_with("plan", result["operation"])
        self.assertNotIn("execution", result)

    def test_window_request_keeps_size_and_requires_side_face(self):
        text = "Pode abrir uma janela de 3 por 2 nessa parede?"
        context = {**self.context, "target": {"position": [10, 66, 2], "face": "+X"}}
        with patch("natural.translate", side_effect=AssertionError("explicit window must bypass the model")):
            world = Mock(return_value={"can_apply": True})
            result = natural.execute_request(text, context, self.options, world)
            self.assertEqual((result["operation"]["width"], result["operation"]["height"]), (3, 2))
            world.reset_mock()
            context["target"]["face"] = "+Y"
            with self.assertRaisesRegex(ValueError, "face lateral"):
                natural.execute_request(text, context, self.options, world)
            world.assert_not_called()

    def test_misread_window_resumes_as_cut_and_exposes_neighborhoods(self):
        text = "Abra uma janela pequena nessa parede"
        context = {**self.context, "target": {"position": [10, 66, 2], "face": "+X"},
                   "near_player": {"sampled": 27, "air": 19, "blocks": {"Soil_Dirt": 8}},
                   "near_target": {"sampled": 27, "air": 18, "blocks": {"Rock_Stone": 9}}}
        world = Mock(return_value={"can_apply": True})
        with patch("natural.translate", return_value={"op": "box"}) as translate:
            question = natural.execute_request(text, context, self.options, world)
        world.assert_not_called()
        self.assertIn('"near_target"', translate.call_args.args[0])
        self.assertIn('"near_player"', translate.call_args.args[0])
        job = {"text": text, "context": context, "resume": question["resume"],
               "history": [{"question": question["question"], "answer": "3 por 2"}]}
        with patch("natural.translate", side_effect=AssertionError("dimensions must reuse the intent")):
            result = natural.execute_game_job(job, self.options, world, {})
        self.assertEqual(result["operation"]["op"], "wall_opening")
        self.assertEqual(result["operation"]["width"], 3)

    def test_contextual_removals_use_ground_or_look_without_model(self):
        context = {**self.context, "target": {"position": [5, 65, 2]}, "ground": {"position": [3, 64, 2]}}
        cases = [
            ("Remova a porta na minha frente", "remove_door", "target"),
            ("Destrua esta árvore", "remove_tree", "target"),
            ("Remova 1 nível de blocos abaixo de onde estou", "level_ground", "ground"),
            ("1 bloco abaixo e blocos conectados na mesma altura", "level_ground", "ground"),
            ("Nivele o terreno abaixo de mim em 1 bloco", "level_ground", "ground"),
        ]
        with patch("natural.translate", side_effect=AssertionError("explicit removal must bypass the model")):
            for text, op, anchor in cases:
                with self.subTest(text=text):
                    world = Mock(return_value={"can_apply": True})
                    result = natural.execute_request(text, context, self.options, world)
                    world.assert_called_once_with("plan", {"op": op, "expected_anchor": context[anchor]["position"]})
                    self.assertNotIn("execution", result)

    def test_tree_without_target_cannot_preview_a_different_edit(self):
        world = Mock()
        with patch("natural.translate", side_effect=AssertionError("explicit removal must bypass the model")), \
             self.assertRaisesRegex(ValueError, "tronco"):
            natural.execute_request("Destrua esta árvore", self.context, self.options, world)
        world.assert_not_called()


if __name__ == "__main__":
    unittest.main()
