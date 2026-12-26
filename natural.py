#!/usr/bin/env python3
"""Transforma um pedido em português em uma operação do Mestre de Obras."""
import argparse
import json
import os
import random
import re
import subprocess
import sys
import time
import unicodedata
from pathlib import Path
from urllib.error import URLError
from urllib.request import ProxyHandler, Request, build_opener

from mcp import AREA, PLAN_FIELDS, call_world, schema

DEFAULT_MODEL = "qwen2.5-coder:1.5b"
LOCAL_HTTP = build_opener(ProxyHandler({}))
PALETTE = {
    "pedra": "Rock_Stone",
    "tijolo de pedra": "Rock_Stone_Brick",
    "basalto": "Rock_Basalt",
    "arenito": "Rock_Sandstone",
    "madeira": "Wood_Softwood_Planks",
    "carvalho": "Wood_Oak_Trunk",
    "terra": "Soil_Dirt",
    "grama": "Soil_Grass",
    "ar": "air",
    "pilastra": "Rock_Stone_Brick_Pillar_Middle",
    "pilastras": "Rock_Stone_Brick_Pillar_Middle",
}
ROOF_PALETTE = {
    "madeira clara": "Wood_Lightwood_Roof",
    "madeira escura": "Wood_Darkwood_Roof",
    "basalto": "Rock_Basalt_Brick_Roof",
    "pedra": "Rock_Stone_Brick_Roof",
}
DEFAULT_CHOICES = [
    ("Rock_Stone", "Pedra"), ("Rock_Stone_Brick", "Tijolos de pedra"), ("Rock_Basalt", "Basalto"),
    ("Rock_Sandstone", "Arenito"), ("Wood_Softwood_Planks", "Tábuas de madeira"), ("Soil_Dirt", "Terra"),
]
DEFAULT_ROOFS = [
    ("Wood_Lightwood_Roof", "Telhado de madeira clara"), ("Wood_Darkwood_Roof", "Telhado de madeira escura"),
    ("Rock_Stone_Brick_Roof", "Telhado de tijolos de pedra"), ("Rock_Basalt_Brick_Roof", "Telhado de basalto"),
]
MATERIAL_REQUIRED = {"place", "box", "walls", "sphere", "cylinder", "pyramid", "line", "replace", "formula",
                     "heightmap", "cabin", "tower", "bridge", "stairs", "replace_roof"}
MATERIAL_LABELS = {"block": "material principal", "accent": "material dos detalhes", "match": "material de origem",
                   "floor": "material do piso"}
COORDINATES = re.compile(r"\[\s*-?\d+\s*,\s*-?\d+\s*,\s*-?\d+\s*\]")
NUMBERS = re.compile(r"\b(?:\d+|um|uma|dois|duas|três|tres|quatro|cinco|seis|sete|oito|nove|dez)\b", re.IGNORECASE)
WINDOW_SIZE = r"(\d{1,3})(?:\s+blocos?(?:\s+de largura)?)?\s*(?:por|x|×)\s*(\d{1,3})(?:\s+blocos?(?:\s+de altura)?)?"
WINDOW_REQUEST = re.compile(
    r"(?:por favor[, ]+)?(?:(?:você\s+)?(?:pode|consegue)\s+)?(?:abra|abrir|abre|fa[çc]a|fazer|recorte|crie)"
    r"\s+(?:uma?\s+)?(?:janela|vão(?:\s+de\s+janela)?)"
    rf"(?:\s+de\s+{WINDOW_SIZE})?\s+(?:nesta|nessa|na)\s+parede"
    rf"(?:\s+de\s+{WINDOW_SIZE})?(?:[, ]+por favor)?[.?!]?", re.IGNORECASE,
)
REMOVE_OBJECT = re.compile(
    r"(?:por favor[, ]+)?(?:(?:voce\s+)?(?:pode|consegue)\s+)?"
    r"(?:remov[ea]r?|retir[ea]r?|tire|tirar|quebr[ea]r?|destru[ai]r?|destrua|derrub[ea]r?|corte|cortar)\s+"
    r"(?:o|a|esse|essa|este|esta|aquela)\s+(porta|arvore)"
    r"(?:\s+(?:que esta\s+)?(?:na minha frente|a minha frente|em frente a mim|do meu lado|na mira|aqui|"
    r"em que estou mirando|que estou olhando|que estou mirando))?"
    r"(?:[, ]+por favor)?[.?!]?",
)
LEVEL_REQUEST = re.compile(
    r"(?:(?:por favor[, ]+)?(?:remov[ea]r?|abaix[ea]r?|baix[ea]r?|tire|tirar|corte|cortar)\s+)?"
    r"(?:(?:so|apenas)\s+)?(?:1|um|uma)\s+(?:(?:nivel|camada)(?:\s+de\s+blocos)?|bloco)\s+"
    r"(?:abaixo(?:\s+de\s+onde\s+estou|\s+dos\s+meus\s+pes)?|d[oa]\s+(?:chao|terreno)(?:\s+onde\s+estou)?)"
    r"(?:\s+e\s+(?:os\s+)?blocos\s+conectados\s+na\s+mesma\s+altura)?[.?!]?",
)
LEVEL_SURFACE = re.compile(r"(?:nivele|nivelar|aplane|aplanar|rebaixe|rebaixar)\s+(?:o\s+)?(?:terreno|chao)"
                           r"(?:\s+(?:sob meus pes|abaixo de mim|onde estou|aqui))?(?:\s+(?:em\s+)?(?:um|1)\s+bloco)?[.?!]?")
LOOK_REMOVALS = {"remove_tree": "Mire no tronco ou num galho da árvore e reenvie o pedido.",
                 "remove_door": "Mire diretamente na porta e reenvie o pedido."}


def intent_schema(operations, fields):
    properties = {"op": {"type": "string", "enum": operations}}
    properties.update({key: value for key, value in PLAN_FIELDS.items() if key in fields.split()})
    if "text" in fields.split():
        properties["text"] = {"type": "string"}
    return schema(properties, ["op"])


REGION = "from to at size"
OVERWRITABLE = set(PLAN_FIELDS["op"]["enum"]) - {
    "remove", "remove_walls", "replace", "remove_wall", "lower_floor", "corners", "replace_roof", "align_roof",
    "carve", "tunnel", "cave", "railway", "wall_opening", "level_ground", *LOOK_REMOVALS,
}
ORIGIN = re.compile(
    r"\b(?:em|na origem|no ponto|a origem (?:é|e|fica em))\s*[:=]?\s*"
    r"\[\s*(-?\d{1,10})\s*,\s*(-?\d{1,10})\s*,\s*(-?\d{1,10})\s*\]",
    re.IGNORECASE,
)
AT_OPERATIONS = {
    "place", "box", "walls", "sphere", "cylinder", "pyramid", "formula", "heightmap", "cabin", "tower",
    "bridge", "stairs", "cave", "carve", "lower_floor", "replace", "remove", "remove_walls",
}
FORMAT = {"oneOf": [
    intent_schema(["place"], "at block reference"),
    intent_schema(["box", "sphere", "cylinder", "pyramid"], REGION + " block hollow"),
    intent_schema(["walls", "stairs"], REGION + " block"),
    intent_schema(["cabin", "tower", "bridge"], REGION + " block accent"),
    intent_schema(["remove", "remove_walls"], REGION + " match reference"),
    intent_schema(["replace"], REGION + " block match reference"),
    intent_schema(["line"], "from to block"),
    intent_schema(["copy"], "from to at"),
    intent_schema(["scale"], REGION),
    intent_schema(["formula", "heightmap"], REGION + " block match hollow expression"),
    intent_schema(["carve"], REGION + " match hollow expression"),
    intent_schema(["tunnel"], "from to via width height profile block floor"),
    intent_schema(["cave"], REGION + " rooms cover"),
    intent_schema(["railway"], "from to via block floor grade_run clearance support_depth"),
    intent_schema(["remove_wall"], REGION),
    intent_schema(["remove_door", "remove_tree", "level_ground"], ""),
    intent_schema(["wall_opening"], "width height"),
    intent_schema(["lower_floor"], "at size"),
    intent_schema(["corners"], REGION + " block"),
    intent_schema(["replace_roof"], "from to block match reference"),
    intent_schema(["align_roof"], "from to reference"),
    intent_schema(["inspect"], REGION),
    intent_schema(["context", "undo"], ""),
    intent_schema(["blocks", "native", "clarify"], "text"),
]}

PROMPT = """Converta um pedido de construção Hytale em um único objeto JSON. Ponha op primeiro.
Use números absolutos [x,y,z] em at (origem) e from e to (cantos inclusivos).
size é [largura X, altura Y, profundidade Z]. Omita coordenadas se não pedidas.
Parede reta: box com profundidade 1. walls e remove_walls fazem ou removem as quatro laterais.
Se souber qual edição fazer mas faltar o material, preserve op e os parâmetros e omita block: o jogo vai perguntar. Se o jogador delegar o material, também omita block.
Esfera: sphere com size=[diâmetro,diâmetro,diâmetro]. Oco, oca ou vazado usa hollow=true.
Ponte: bridge. Torre: tower. Cabana: cabin. Escada: stairs. O material dos detalhes vai em accent.
Para copiar: copy com from/to, at de destino. Para esticar ou encolher: scale com from/to e size final.
Em replace, block é o novo material e match é o antigo. Em remove não inclua block.
Copie a expressão matemática inteira para expression. Use formula para colocar blocos e carve para cavar ou apagar. Ambos selecionam expressão <= 0.
heightmap usa a expressão como altura. x,y,z na expressão são locais. Use os materiais como escritos ou o ID exato.
Para preencher só vazios use formula com match="air".
Túnel: tunnel com from, to, width e height. Teto em arco é padrão. via é uma lista de pontos intermediários.
Caverna: cave com at/size e rooms. Trilhos: railway com from/to, via opcional, floor para a base. Informe pontos reais.
Use text só em native (comando do Hytale), blocks (busca) e clarify (pergunta). Evite inventar coordenadas.
near_player e near_target listam os blocos mais comuns perto do jogador e do alvo. target.kind distingue porta, madeira de árvore, folhas e terra. Use esses dados para perguntar quando faltar uma referência. As amostras não indicam os limites de uma construção.
Se o pedido disser "na seleção", use a seleção do jogo sem repetir from/to. Em scale, size é o tamanho final.
Para um bloco apontado, use reference="look". Para trocar a madeira do telhado, replace_roof exige o novo material.
Para corrigir rotações do telhado, use align_roof. Para trocar cantos de uma construção por pilastras, use corners.
Para baixar uma camada conectada de terra ou grama sob o jogador, use level_ground. Para remover uma camada retangular com dimensões, use lower_floor.
Remova porta com remove_door e árvore com remove_tree. Para derrubar uma só parede apontada, use remove_wall.
Casa nova pequena: cabin. Para editar uma casa inteira existente, peça seleção ou limites com clarify.
Para abrir uma janela ou recortar um vão na parede apontada, use wall_opening, com width e height se informadas.
Exemplos:
"parede de pedra de 9 de largura por 4 de altura" => {"op":"box","size":[9,4,1],"block":"pedra"}
"faça uma parede de 5 de largura por 3 de altura com qualquer bloco" => {"op":"box","size":[5,3,1]}
"cabana 7 por 6 por 9 de madeira com telhado de pedra" => {"op":"cabin","size":[7,6,9],"block":"madeira","accent":"pedra"}
"remova só as paredes da seleção" => {"op":"remove_walls"}
"troque terra por pedra na seleção" => {"op":"replace","block":"pedra","match":"terra"}
"redimensione a seleção para largura 12, altura 8 e profundidade 3" => {"op":"scale","size":[12,8,3]}
"esfera oca de pedra diâmetro 7 na origem x=10 y=80 z=-5" => {"op":"sphere","at":[10,80,-5],"size":[7,7,7],"block":"pedra","hollow":true}
"ponte com 4 de largura, 3 de altura e 12 de comprimento, pedra e corrimão de madeira" => {"op":"bridge","size":[4,3,12],"block":"pedra","accent":"madeira"}
"em uma área 10x10x10, coloque pedra onde x^2+y^2+z^2-64 <= 0" => {"op":"formula","size":[10,10,10],"block":"pedra","expression":"x^2+y^2+z^2-64"}
"escave uma região 7x7x7 em [4,60,8] usando (x-3)^2+(y-3)^2+(z-3)^2-4 <= 0" => {"op":"carve","at":[4,60,8],"size":[7,7,7],"expression":"(x-3)^2+(y-3)^2+(z-3)^2-4"}
"troque esse telhado por madeira escura" => {"op":"replace_roof","block":"madeira escura"}
"troque a madeira desse telhado" => {"op":"replace_roof"}
"conserte as telhas que estão viradas errado" => {"op":"align_roof"}
"remova um nível do chão onde estou" => {"op":"level_ground"}
"remova a porta na minha frente" => {"op":"remove_door"}
"destrua esta árvore" => {"op":"remove_tree"}
"troque os cantos dessa construção por pilastras" => {"op":"corners","block":"pilastra"}
"derrube essa parede" => {"op":"remove_wall"}
"abra uma janela de 3 por 2 nesta parede" => {"op":"wall_opening","width":3,"height":2}
"cave um túnel em arco de largura 5 e altura 4, de [0,70,0] até [16,70,8] passando por [10,70,0]" => {"op":"tunnel","from":[0,70,0],"to":[16,70,8],"via":[[10,70,0]],"width":5,"height":4}
"escave três câmaras em uma região de 22 por 9 por 8 em [10,65,10]" => {"op":"cave","at":[10,65,10],"size":[22,9,8],"rooms":3}
"faça uma linha de trilhos de [0,70,0] até [20,71,0], com base de pedra" => {"op":"railway","from":[0,70,0],"to":[20,71,0],"floor":"pedra"}"""


def installed_gguf(model):
    if not re.fullmatch(r"[\w.-]+(?::[\w.-]+)?", model):
        return None
    name, _, tag = model.partition(":")
    base = Path(os.environ.get("OLLAMA_MODELS") or Path.home() / ".ollama" / "models")
    manifest = base / "manifests" / "registry.ollama.ai" / "library" / name / (tag or "latest")
    if not manifest.is_file():
        return None
    layers = json.loads(manifest.read_text(encoding="utf-8"))["layers"]
    for layer in layers:
        if layer["mediaType"] == "application/vnd.ollama.image.model":
            blob = base / "blobs" / layer["digest"].replace(":", "-", 1)
            if blob.is_file():
                return blob
    return None


def llama(prompt, gguf, threads):
    chatml = f"<|im_start|>system\n{PROMPT}<|im_end|>\n<|im_start|>user\n{prompt}<|im_end|>\n<|im_start|>assistant\n"
    run = subprocess.run([
        "llama-completion", "-m", str(gguf), "-p", chatml, "--no-conversation", "--no-display-prompt",
        "--temp", "0", "--ctx-size", str(4096 if len(prompt) > 1100 else 2048), "-n", "230", "-ngl", "0",
        "--threads", str(threads), "--json-schema", json.dumps(FORMAT),
    ], stdin=subprocess.DEVNULL, capture_output=True, text=True, check=True, timeout=150)
    output = run.stdout.strip()
    result, end = json.JSONDecoder().raw_decode(output)
    if output[end:].strip() not in {"", "[end of text]"}:
        raise ValueError("O modelo retornou texto além do objeto JSON.")
    return result


def translate(prompt, model, gguf, threads):
    if gguf:
        return llama(prompt, gguf, threads)
    payload = {
        "model": model, "stream": False, "format": FORMAT, "keep_alive": "2m",
        "options": {"temperature": 0, "num_ctx": 4096 if len(prompt) > 1100 else 2048,
                    "num_predict": 230, "num_thread": threads},
        "messages": [{"role": "system", "content": PROMPT}, {"role": "user", "content": prompt}],
    }
    request = Request("http://127.0.0.1:11434/api/chat", json.dumps(payload).encode(),
                      headers={"Content-Type": "application/json"})
    try:
        with LOCAL_HTTP.open(request, timeout=120) as response:
            return json.loads(json.load(response)["message"]["content"])
    except URLError as error:
        local = installed_gguf(model)
        if local is None:
            raise ValueError(f"Ollama local indisponível para {model}.") from error
        return llama(prompt, local, threads)


def delegated(text):
    clean = "".join(c for c in unicodedata.normalize("NFD", text.casefold()) if not unicodedata.combining(c))
    clean = clean.strip(" .!?")
    if re.search(r"\b(?:nao|nunca)\s+(?:escolha|use|coloque)\s+(?:qualquer|um\s+bloco\s+aleatorio)\b", clean):
        return False
    return bool(re.search(
        r"\bqualquer\s+(?:tipo\s+de\s+)?(?:bloco|material|madeira)\b"
        r"|\b(?:bloco|material)\s+(?:qualquer|aleatorio)\b|\b(?:voce\s+escolhe|a\s+sua\s+escolha)\b"
        r"|\bescolha\s+(?:voce|por\s+mim|aleatoriamente|o\s+bloco|o\s+material)\b", clean,
    ) or clean in {"qualquer", "qualquer um", "qualquer uma", "tanto faz", "pode escolher", "escolha", "aleatorio"})


def choice(id_, label):
    return {"id": id_, "label": label}


def default_choices(roof):
    return [choice(id_, label) for id_, label in (DEFAULT_ROOFS if roof else DEFAULT_CHOICES)]


def material_options(value, roof=False, world=call_world):
    palette = ROOF_PALETTE if roof else PALETTE
    alias = palette.get(value.strip().casefold(), value.strip())
    if alias == "air" and not roof:
        return alias, []
    if len(alias) < 2:
        return None, []
    result = world("blocks", {"query": alias})
    if isinstance(result, dict) and "error" in result:
        raise ValueError(result["error"])
    eligible = [entry for entry in result if entry["simple"] and (not roof or entry.get("roof"))]
    for entry in eligible:
        if entry["block"].casefold() == alias.casefold():
            return entry["block"], []
    if len(eligible) == 1:
        return eligible[0]["block"], []
    choices = [choice(entry["block"], entry.get("label") or entry["block"].replace("_", " ")) for entry in eligible[:8]]
    return None, choices


def material_question(params, field, value, choices):
    role = MATERIAL_LABELS[field]
    if choices and value:
        question = f'Qual bloco você quer usar para «{value}»?'
    elif value:
        question = f'Não encontrei «{value}». Qual {role} você quer usar?'
    else:
        question = f'Qual {role} você quer usar?'
    return {"question": question, "choices": choices or default_choices(params["op"] == "replace_roof"),
            "resume": {"intent": params, "field": field}}


def run_intent(intent, apply, overwrite=False, context=None, world=call_world, *, allow_any=False, preferred=None):
    if not isinstance(intent, dict):
        raise TypeError("O modelo não retornou um objeto.")
    params = dict(intent)
    operation = params.get("op")
    if operation == "clarify":
        return {"question": params.get("text") or "Qual operação ou material você quer usar?"}
    if operation == "context":
        return world("context", {})
    if operation == "inspect":
        return world("inspect", {key: params[key] for key in AREA if key in params})
    if operation == "blocks":
        return world("blocks", {"query": params.get("text", "")})
    if operation == "native":
        command = params.get("text", "")
        return world("native", {"command": command, "help": not apply})
    if operation == "undo":
        return world("undo", {}) if apply else {"operation": "undo", "requires_apply": True}
    if operation == "formula" and str(params.get("block", "")).strip().casefold() in {"air", "ar"}:
        operation = params["op"] = "carve"
        params.pop("block", None)
    if operation not in PLAN_FIELDS["op"]["enum"] or params.keys() - PLAN_FIELDS.keys():
        raise ValueError("O modelo retornou uma operação ou campo inválido.")
    params.pop("overwrite", None)
    params.pop("excavate", None)
    params.pop("expected_anchor", None)
    params.pop("expected_face", None)
    if context is not None and (operation in LOOK_REMOVALS or operation == "level_ground"):
        kind = "ground" if operation == "level_ground" else "target"
        anchor = (context.get(kind) or {}).get("position")
        if anchor is None:
            raise ValueError(LOOK_REMOVALS.get(operation, "Fique em cima da camada de terra ou grama que quer baixar."))
        params["expected_anchor"] = anchor
    if operation == "wall_opening" and context is not None:
        target = context.get("target") or {}
        face = target.get("face")
        if face not in {"-X", "+X", "-Z", "+Z"} or "position" not in target:
            raise ValueError("Mire na face lateral da parede onde você quer abrir a janela e reenvie o pedido.")
        params["expected_anchor"] = target["position"]
        params["expected_face"] = face
    if overwrite and operation in OVERWRITABLE:
        params["overwrite"] = True
    if overwrite and operation == "railway":
        params["excavate"] = True
    if operation == "corners" and not params.get("block"):
        params["block"] = "pilastra"
    explicit = any(key in params for key in ("at", "from", "to"))
    if operation == "corners" and context is not None and not explicit and "size" not in params and "selection" not in context:
        return {"question": "Selecione a construção no Criativo ou informe as coordenadas dos dois cantos opostos."}
    reference = params.get("reference")
    anchored_shapes = {"place", "box", "walls", "sphere", "cylinder", "pyramid", "formula", "heightmap",
                       "cabin", "tower", "bridge", "stairs"}
    if context and not explicit and reference is None and operation in anchored_shapes:
        if operation == "place" or "size" in params or "selection" not in context:
            if "default_origin" in context:
                params["at"] = context["default_origin"]
        else:
            params["from"] = context["selection"]["from"]
            params["to"] = context["selection"]["to"]
    if not explicit and reference != "selection" and context is not None:
        if operation == "lower_floor" or reference == "ground":
            anchor = context.get("ground")
        elif operation in {"replace_roof", "align_roof", "remove_wall"} or reference == "look":
            anchor = context.get("target")
        else:
            anchor = None
        if anchor:
            params["expected_anchor"] = anchor["position"]
    roof = operation == "replace_roof"
    random_field = None
    random_ids = []
    for field in MATERIAL_LABELS:
        required = (field == "block" and operation in MATERIAL_REQUIRED) or (
            field == "match" and operation == "replace" and reference is None
        )
        if field not in params and not required:
            continue
        value = params.get(field)
        if value is not None and not isinstance(value, str):
            raise ValueError(f"Informe o material em {field}.")
        value = (value or "").strip()
        if (roof and field == "block" and value.casefold() in {"madeira", "wood"}) or delegated(value):
            value = ""
        exact, choices = material_options(value, roof, world) if value else (None, [])
        if exact:
            params[field] = exact
        elif allow_any and (field == "block" or field == preferred) and field != "match":
            options = choices or default_choices(roof)
            ids = [entry["id"] for entry in options]
            random.shuffle(ids)
            params[field] = ids[0]
            random_field, random_ids = field, ids
        else:
            return material_question(params, field, value, choices)
    preview = world("plan", params)
    if random_field:
        for candidate in random_ids[1:]:
            if preview.get("reason") != "missing_materials":
                break
            params[random_field] = candidate
            preview = world("plan", params)
    result = {"operation": params, "preview": preview}
    if missing := preview.get("missing_materials"):
        result["message"] = "Faltam " + ", ".join(f'{item["quantity"]}× {item["item"]}' for item in missing) + "."
    if apply and preview.get("can_apply"):
        result["execution"] = world("apply", {"plan_id": preview["plan_id"]})
    return result


def timed(timings, step, callback, *args):
    start = time.monotonic_ns()
    try:
        return callback(*args)
    finally:
        timings[step] = timings.get(step, 0) + round((time.monotonic_ns() - start) / 1_000_000)


def direct_intent(request):
    text = " ".join(request.split())
    if window := WINDOW_REQUEST.fullmatch(text):
        first_width, first_height, last_width, last_height = window.groups()
        width, height = (first_width, first_height) if first_width else (last_width, last_height)
        return {"op": "wall_opening", "width": int(width), "height": int(height)} if width else {"op": "wall_opening"}
    clean = "".join(char for char in unicodedata.normalize("NFD", text.casefold())
                    if not unicodedata.combining(char) and char not in '"“”')
    if removal := REMOVE_OBJECT.fullmatch(clean):
        return {"op": "remove_door" if removal[1] == "porta" else "remove_tree"}
    if LEVEL_REQUEST.fullmatch(clean) or LEVEL_SURFACE.fullmatch(clean):
        return {"op": "level_ground"}
    return None


def execute_request(request, context, options, world=call_world, timings=None, history=()):
    if context is None:
        prompt = request
    else:
        prompt = f'Contexto do jogo: {json.dumps(context, ensure_ascii=False)}\nPedido: {request}'
    if history:
        transcript = "\n".join(f'Pergunta: {turn["question"]}\nResposta do jogador: {turn["answer"]}' for turn in history)
        prompt += "\nComplete o pedido original com as respostas a seguir.\n" + transcript
    timings = {} if timings is None else timings
    intent = direct_intent(request) if not history and options.expression is None else None
    if intent is None:
        intent = timed(timings, "model", translate, prompt, options.model, options.gguf, options.threads)
    origins = {tuple(map(int, match)) for match in ORIGIN.findall(request)}
    if (isinstance(intent, dict) and intent.get("op") in AT_OPERATIONS and len(origins) == 1
            and not any(key in intent for key in ("from", "to", "reference"))):
        intent["at"] = list(origins.pop())
    if options.expression is not None:
        if intent.get("op") not in {"formula", "carve", "heightmap"}:
            raise ValueError("--expression exige uma operação de fórmula, escavação por fórmula ou mapa de alturas.")
        intent["expression"] = options.expression
    if options.translate_only:
        return intent
    if isinstance(intent, dict) and intent.get("op") in {"box", "walls"} and re.search(
        r"\b(?:abra|abrir|recorte|recortar)\b[^.!?]*\bjanela\b[^.!?]*\bparede\b", request.casefold(),
    ):
        return {"question": "Qual largura e altura você quer para o vão na parede da mira? Por exemplo, 3 por 2.",
                "resume": {"intent": {"op": "wall_opening"}, "field": "window_size"}}
    if isinstance(intent, dict) and intent.get("op") == "box" and re.search(r"\bparede\b", request.casefold()):
        description = " ".join([request, *(turn["answer"] for turn in history)]).casefold()
        block = str(intent.get("block") or "").casefold()
        item = PALETTE.get(block, block).casefold()
        aliases = [alias for alias, target in PALETTE.items() if target.casefold() == item]
        mentioned = any(re.search(rf"\b{re.escape(name)}\b", description) for name in [block, item, *aliases] if name)
        if block in {"bloco", "material", "block"} or not mentioned:
            intent.pop("block", None)
        has_selection = (context or {}).get("selection") and "seleção" in description
        if (len(COORDINATES.findall(description)) < 2 and not has_selection
                and len([v for v in NUMBERS.findall(COORDINATES.sub("", description)) if v not in {"um", "uma"}]) < 2):
            intent.pop("size", None)
            return {"question": "Qual largura e altura a parede deve ter? Por exemplo, 8 por 4.",
                    "resume": {"intent": intent, "field": "wall_size"}}

    def timed_world(name, arguments):
        return timed(timings, name, world, name, arguments)

    delegated_choice = delegated(request) or bool(history and delegated(history[-1]["answer"]))
    return run_intent(intent, options.apply, options.overwrite, context, timed_world, allow_any=delegated_choice)


def execute_game_job(job, options, world, timings):
    if resume := job.get("resume"):
        intent = dict(resume["intent"])
        field = resume["field"]
        answer = job["history"][-1]["answer"]
        choose_any = delegated(answer) or delegated(job["text"])
        if field in {"wall_size", "window_size"}:
            dimensions = [int(value) for value in re.findall(r"(?<![\d-])-?\d+", answer)]
            if field == "window_size":
                if len(dimensions) != 2 or not (1 <= dimensions[0] <= 16 and 1 <= dimensions[1] <= 15):
                    return {"question": "Informe largura de 1 a 16 e altura de 1 a 15, como 3 por 2.", "resume": resume}
                intent["width"], intent["height"] = dimensions
            elif len(dimensions) != 2 or any(not 1 <= value <= 128 for value in dimensions):
                return {"question": "Qual largura e altura? Use dois números entre 1 e 128, como 8 por 4.", "resume": resume}
            else:
                intent["size"] = [*dimensions, 1]
        else:
            intent[field] = "" if delegated(answer) else answer

        def timed_world(name, arguments):
            return timed(timings, name, world, name, arguments)

        return run_intent(intent, False, context=job["context"], world=timed_world,
                          allow_any=choose_any, preferred=field)
    return execute_request(job["text"], job["context"], options, world, timings, job.get("history", ()))


def serve(options):
    print("Agente do Mestre de Obras aguardando pedidos de /obra e /obras.", flush=True)
    while True:
        try:
            job = call_world("prompt_next", {}, game_worker=True)
        except (ValueError, OSError):
            time.sleep(1)
            continue
        if "id" not in job:
            time.sleep(.25)
            continue
        job_id = job["id"]

        def world(name, arguments, *, active_id=job_id):
            return call_world("prompt_tool", {"id": active_id, "tool": name, "arguments": arguments}, game_worker=True)

        timings = {}
        start = time.monotonic_ns()
        try:
            result = execute_game_job(job, options, world, timings)
            if not isinstance(result, dict):
                result = {"result": result}
        except (TypeError, ValueError, OSError, subprocess.SubprocessError) as error:
            result = {"error": str(error)[:500]}
        timings["total"] = round((time.monotonic_ns() - start) / 1_000_000)
        result["timings_ms"] = timings
        try:
            response = call_world("prompt_done", {"id": job_id, "result": result}, game_worker=True)
            print(json.dumps({"id": job_id, "timings_ms": timings, "delivery": response}, ensure_ascii=False), flush=True)
        except (ValueError, OSError) as error:
            print(f"Resposta do jogo indisponível: {error}", file=sys.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("request", nargs="?", help="Pedido em português")
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--gguf", type=Path, help="Qwen2.5 em GGUF para uso direto com llama.cpp")
    parser.add_argument("--threads", type=int, choices=range(1, 17), default=4, metavar="1–16")
    parser.add_argument("--overwrite", action="store_true", help="Permite sobreposição ou escavação do traçado de trilhos")
    parser.add_argument("--expression", help="Usa esta expressão literal em formula, carve ou heightmap")
    parser.add_argument("--timings", action="store_true", help="Mostra tempos do modelo e das chamadas ao mundo")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--serve", action="store_true", help="Recebe pedidos enviados no Hytale e devolve a prévia")
    mode.add_argument("--apply", action="store_true", help="Confirma automaticamente a edição descrita no pedido")
    mode.add_argument("--translate-only", action="store_true", help="Mostra o JSON do modelo sem consultar o jogo")
    args = parser.parse_args()
    if args.serve:
        if args.request is not None or args.expression is not None or args.overwrite:
            parser.error("--serve recebe texto do jogo e usa a prévia padrão")
        try:
            return serve(args)
        except KeyboardInterrupt:
            return 0
    if args.request is None:
        parser.error("informe um pedido ou use --serve")
    try:
        context = None
        timings = {}
        start = time.monotonic_ns()
        if not args.translate_only:
            context = timed(timings, "context", call_world, "context", {})
            if "error" in context:
                raise ValueError(context["error"])
        result = execute_request(args.request, context, args, timings=timings)
        if args.timings:
            timings["total"] = round((time.monotonic_ns() - start) / 1_000_000)
            print(json.dumps({"timings_ms": timings}), file=sys.stderr)
    except (TypeError, ValueError, OSError, subprocess.SubprocessError) as error:
        print(str(error), file=sys.stderr)
        return 1
    print(json.dumps(result, ensure_ascii=False, indent=2))
    outcomes = (result, result.get("preview", {}), result.get("execution", {})) if isinstance(result, dict) else ()
    return int(any("error" in output for output in outcomes))


if __name__ == "__main__":
    raise SystemExit(main())
