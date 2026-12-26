#!/usr/bin/env python3
"""Servidor MCP stdio e ponte local com o plugin Hytale."""
import json
import os
import pwd
import stat
import sys
import tempfile
import time
import uuid
from pathlib import Path

VERSIONS = {"2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25"}
LATEST = "2025-11-25"
POINT = {"type": "array", "items": {"type": "integer"}, "minItems": 3, "maxItems": 3}
TEXT = {"type": "string"}
BOOL = {"type": "boolean"}
AREA = {
    "from": {**POINT, "description": "Canto inicial [x,y,z] absoluto."},
    "to": {**POINT, "description": "Canto final inclusivo."},
    "at": {**POINT, "description": "Origem [x,y,z] absoluta. Se omitida, use default_origin."},
    "size": {**POINT, "description": "Dimensões [largura,altura,profundidade]."},
}
OPERATIONS = [
    "place", "box", "walls", "replace", "remove", "remove_walls", "line", "sphere", "cylinder",
    "pyramid", "formula", "heightmap", "copy", "scale", "cabin", "tower", "bridge", "stairs",
    "remove_wall", "wall_opening", "lower_floor", "level_ground", "remove_door", "remove_tree",
    "corners", "replace_roof", "align_roof",
    "tunnel", "cave", "railway", "carve",
]
PLAN_FIELDS = {
    "op": {**TEXT, "enum": OPERATIONS},
    **AREA,
    "block": {**TEXT, "description": "ID do material. Consulte blocks se não conhecer."},
    "accent": {**TEXT, "description": "Material secundário para cabin, tower ou bridge."},
    "match": {**TEXT, "description": "ID dos blocos afetados em remoção, substituição ou fórmula. air restringe aos vazios."},
    "overwrite": {**BOOL, "description": "Permite sobrescrever obstáculos. Padrão false."},
    "hollow": {**BOOL, "description": "Casca de um bloco em box, sphere, cylinder, pyramid, formula ou heightmap."},
    "expression": {**TEXT, "description": "Fórmula escrita pelo agente ou jogador. x,y,z locais. formula preenche f<=0; carve escava f<=0; heightmap usa f como altura."},
    "reference": {**TEXT, "enum": ["look", "ground", "selection"],
                  "description": "Use look para o bloco mirado e ground para o piso. Nas operações de telhado, use look ou selection."},
    "expected_anchor": {**POINT, "description": "Posição da mira ou piso retornada no context. Recusa o plano se a referência mudar."},
    "expected_face": {**TEXT, "enum": ["-X", "+X", "-Z", "+Z"],
                      "description": "Face da mira retornada em context.target.face para wall_opening."},
    "via": {"type": "array", "items": POINT, "maxItems": 12, "description": "Pontos absolutos intermediários de tunnel ou railway."},
    "width": {"type": "integer", "minimum": 1, "maximum": 17, "description": "Túnel: 2 a 17. Vão de janela: 1 a 16, padrão 2."},
    "height": {"type": "integer", "minimum": 1, "maximum": 15, "description": "Túnel: 2 a 15. Vão de janela: 1 a 15, padrão 1."},
    "profile": {**TEXT, "enum": ["arched", "flat"], "description": "Perfil do teto, em arco por padrão."},
    "floor": {**TEXT, "description": "ID do piso do túnel ou da base e pilares da linha de trilhos."},
    "rooms": {"type": "integer", "minimum": 1, "maximum": 6, "description": "Câmaras conectadas na caverna."},
    "cover": {"type": "integer", "minimum": 0, "maximum": 8, "description": "Camadas sólidas mínimas acima da caverna. Padrão 2."},
    "grade_run": {"type": "integer", "minimum": 2, "maximum": 24, "description": "Distância horizontal mínima entre degraus do trilho. Padrão 4."},
    "clearance": {"type": "integer", "minimum": 0, "maximum": 8, "description": "Espaço livre acima da linha de trilhos. Padrão 2."},
    "excavate": {**BOOL, "description": "Autoriza a linha de trilhos a abrir passagem em terreno ocupado."},
    "support_depth": {"type": "integer", "minimum": 0, "maximum": 24, "description": "Profundidade máxima dos pilares sob o leito. Requer floor."},
}


def schema(properties, required=()):
    return {"type": "object", "properties": properties, "required": list(required), "additionalProperties": False}


def tool(name, description, properties, required=(), read_only=False):
    return {
        "name": name,
        "description": description,
        "inputSchema": schema(properties, required),
        "annotations": {"readOnlyHint": read_only, "openWorldHint": False},
    }


TOOLS = [
    tool("context", "Informe modo, posição, vetor da mira, bloco mirado, piso, seleção do Criativo e uma amostra 3×3×3 de blocos perto do jogador e do alvo.", {}, read_only=True),
    tool("blocks", "Busque IDs de blocos por trecho do nome em inglês. Retorna item e compatibilidade com o planejador.", {"query": TEXT}, ["query"], True),
    tool("inspect", "Conte os blocos de uma área. Use from/to, at/size ou seleção do Criativo.", AREA, read_only=True),
    tool("plan", "Calcule uma prévia e o custo sem editar. Use at/size ou from/to. walls e remove_walls afetam as laterais. "
         "copy exige destino at. scale usa size; sem at, redimensiona a origem no lugar. cabin, tower, bridge e stairs são modelos completos. "
         "bridge e stairs seguem +Z. Para parede reta use box com espessura 1. remove_wall usa a parede na mira ou área. "
         "wall_opening recorta uma janela na face lateral mirada. Use width, height, expected_anchor e expected_face. "
         "remove_door remove a porta nativa na mira. remove_tree remove tronco, galhos e copa da árvore na mira. "
         "level_ground baixa em um bloco o terreno exposto e conectado sob os pés; lower_floor remove uma camada retangular. "
         "corners usa a seleção ou área da construção. replace_roof troca o material "
         "preservando peças e rotações, align_roof corrige rotações quando vizinhos concordam. tunnel liga from, via e to com teto em arco. "
         "cave escava câmaras em uma região. railway liga from, via e to com trilho nativo, curvas e rampas. "
         "Use formula com match=air para preencher vazios e carve para escavar pela expressão. Só execute apply se can_apply for true.",
         PLAN_FIELDS, ["op"], True),
    tool("apply", "Execute plan_id após conferir área e materiais. Aventura consome itens e recusa o pedido se eles faltarem.", {"plan_id": TEXT}, ["plan_id"]),
    tool("undo", "Desfaça a última edição própria do MCP no Criativo.", {}),
    tool("native", "Use o BuilderTools do Hytale no Criativo. Sem command, lista comandos; help=true mostra uso. "
         "O comando executado envia o resultado ao chat do jogo.", {"command": TEXT, "help": BOOL}),
]
TOOLS_BY_NAME = {entry["name"]: entry for entry in TOOLS}
INSTRUCTIONS = (
    "Use context para obter posição, bloco na mira, piso e seleção. Para pedidos como 'esse telhado', use expected_anchor "
    "com a posição da mira retornada. Para cantos da construção, requeira uma seleção ou limites da construção. "
    "Use near_player e near_target para nomear materiais próximos em perguntas. São amostras, sem limites de estruturas. "
    "Use blocks para achar IDs e plan antes de apply. "
    "Use at/size para uma construção e from/to para selecionar uma região existente. "
    "Em Aventura, responda com item e quantidade de missing_materials. Após a aplicação, informe os itens de recovered (inventário) e dropped (chão), se houver. "
    "Use native para operações que dependem da seleção, do clipboard ou de assets nativos."
)


def call_world(name, arguments, *, game_worker=False):
    worker_calls = {"prompt_next", "prompt_tool", "prompt_done"}
    if not isinstance(name, str) or not isinstance(arguments, dict) or (
        name not in TOOLS_BY_NAME and (not game_worker or name not in worker_calls)
    ):
        raise ValueError("Ferramenta ou argumentos inválidos.")
    home = Path(pwd.getpwuid(os.geteuid()).pw_dir)
    folder = Path(os.environ.get("HYTALE_BUILD_MCP_DIR") or home / ".hytale-build-mcp")
    try:
        info = folder.lstat()
        if not stat.S_ISDIR(info.st_mode) or info.st_uid != os.geteuid() or stat.S_IMODE(info.st_mode) != 0o700:
            raise ValueError(f"Caixa local com acesso inválido: {folder}")
        ready = json.loads((folder / "ready.json").read_text(encoding="utf-8"))
    except FileNotFoundError as exc:
        raise ValueError(f"O plugin Hytale não está ativo em {folder}.") from exc

    suffix = uuid.uuid4().hex + ".json"
    request = folder / ("request-" + suffix)
    response = folder / ("response-" + suffix)
    envelope = {"instance": ready["instance"], "tool": name, "arguments": arguments}
    payload = json.dumps(envelope, ensure_ascii=False, allow_nan=False)
    if len(payload.encode("utf-8")) > 32768:
        raise ValueError("Pedido excede 32 KiB.")

    fd, pathname = tempfile.mkstemp(prefix=".in-", suffix=".tmp", dir=folder)
    temporary = Path(pathname)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            stream.write(payload)
        temporary.replace(request)
        deadline = time.monotonic() + 18
        while time.monotonic() < deadline:
            try:
                return json.loads(response.read_text(encoding="utf-8"))
            except FileNotFoundError:
                time.sleep(0.06)
        try:
            request.unlink()
        except FileNotFoundError:
            try:
                return json.loads(response.read_text(encoding="utf-8"))
            except FileNotFoundError as exc:
                raise ValueError("O plugin recebeu o pedido, mas não respondeu a tempo. Confira o estado antes de repetir.") from exc
        else:
            raise ValueError("O plugin não retirou o pedido da fila antes do prazo.")
    finally:
        for path in (temporary, request, response):
            path.unlink(missing_ok=True)


def dispatch(method, params):
    if method == "initialize":
        version = params.get("protocolVersion")
        return {
            "protocolVersion": version if isinstance(version, str) and version in VERSIONS else LATEST,
            "serverInfo": {"name": "mestre-de-obras", "version": "0.4.4"},
            "capabilities": {"tools": {}},
            "instructions": INSTRUCTIONS,
        }
    if method == "ping":
        return {}
    if method == "tools/list":
        return {"tools": TOOLS}
    if method != "tools/call":
        raise NotImplementedError(method)
    try:
        result = call_world(params.get("name"), params.get("arguments", {}))
    except (OSError, ValueError) as exc:
        result = {"error": str(exc)}
    body = result if isinstance(result, dict) else {"result": result}
    return {
        "content": [{"type": "text", "text": json.dumps(body, ensure_ascii=False)}],
        "structuredContent": body,
        "isError": "error" in body,
    }


def failure(request_id, code, message):
    return {"jsonrpc": "2.0", "id": request_id, "error": {"code": code, "message": message}}


def respond(line):
    try:
        request = json.loads(line)
    except (json.JSONDecodeError, UnicodeError):
        return failure(None, -32700, "JSON inválido")
    if not isinstance(request, dict) or request.get("jsonrpc") != "2.0" or not isinstance(request.get("method"), str):
        return failure(None, -32600, "Pedido JSON-RPC inválido")
    if "id" not in request:
        return None
    request_id = request["id"]
    params = request.get("params", {})
    if not isinstance(params, dict):
        return failure(request_id, -32602, "params precisa ser um objeto")
    try:
        result = dispatch(request["method"], params)
    except NotImplementedError:
        return failure(request_id, -32601, "Método desconhecido")
    except (KeyError, TypeError, ValueError, OSError) as exc:
        print(f"Build MCP: {exc}", file=sys.stderr)
        return failure(request_id, -32603, "Falha interna")
    return {"jsonrpc": "2.0", "id": request_id, "result": result}


def main():
    for line in sys.stdin.buffer:
        answer = respond(line)
        if answer is not None:
            print(json.dumps(answer, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
