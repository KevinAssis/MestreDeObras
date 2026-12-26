# Mestre de Obras

Português · [English](README.en.md)

Mestre de Obras é um mod para o Hytale **0.8.3** que permite a agentes construir e editar blocos por linguagem natural. Inclui um servidor MCP por stdio e um cliente em português para modelos locais. O agente pode usar o bloco mirado, o piso debaixo do jogador ou a seleção do Criativo como referência.

## Usar no seu Hytale

O ZIP da [release mais recente](https://github.com/KevinAssis/MestreDeObras/releases/latest) contém o JAR, `mcp.py`, `natural.py` e os guias em português e inglês. Extraia o ZIP e mantenha os dois scripts Python na mesma pasta. Ao atualizar, substitua o JAR antigo e reinicie o agente com o `natural.py` novo.

1. Instale o `mestre-de-obras-*.jar` do pacote no servidor (`mods/`) ou em `UserData/Mods/` no singleplayer e habilite o mod nas opções do mundo. No Flatpak, o diretório global padrão é `~/.var/app/com.hypixel.HytaleLauncher/data/Hytale/UserData/Mods/`. O launcher também abre o diretório correto pelo botão **User Data**. [Instalação de mods no Hytale](https://docs.hytale.com/creating-content/asset-packs/)
2. Dentro do mundo, execute `/mestredobras` com uma conta operadora ou com a permissão `buildmcp.use`. Use `/mestredobrasoff` para desvincular. Desconectar do jogo também revoga o vínculo.
3. Use o cliente local em um terminal ou registre o MCP no seu agente. Se o jogo pausar o mundo enquanto estiver no terminal, volte ao jogo para que o servidor possa processar o pedido.

O Java e os scripts usam `~/.hytale-build-mcp` como ponte local com permissões `0700`. Execute o jogo e o cliente com o mesmo usuário do sistema. Para servidores simultâneos, dê a cada instância um diretório absoluto diferente por `HYTALE_BUILD_MCP_DIR` no Java e no cliente. Cada servidor vincula um jogador por vez.

### Linguagem natural com um modelo pequeno

```bash
python3 natural.py 'Faça uma parede de pedra de 9 blocos de largura por 4 de altura'
python3 natural.py --apply 'Faça uma ponte de madeira com largura 5, altura 4 e comprimento 20, com corrimão de pedra'
python3 natural.py --translate-only 'Faça uma esfera oca de basalto com diâmetro 9 em x=100 y=70 z=-20'
```

Sem `--apply`, o cliente mostra a operação interpretada, os limites, a contagem e o orçamento. Use `--apply` para autorizar a interpretação e execução do pedido. Para permitir que uma construção ocupe blocos já preenchidos, use `--overwrite`. A prévia vem antes da execução e uma área obstruída ou um orçamento insuficiente impede a obra. Comandos nativos em modo de prévia mostram a ajuda do Hytale.

O cliente usa o Ollama local com `qwen2.5-coder:1.5b`. Se o Ollama estiver inacessível, usa o GGUF já instalado no cache do Ollama com `llama-completion` e quatro threads de CPU. Para indicar o arquivo diretamente, passe `--gguf /caminho/modelo.gguf`. Para usar outro modelo no Ollama, passe `--model modelo:tag`. O fallback de GGUF usa o formato ChatML do Qwen2.5. `--translate-only` permite avaliar um pedido sem o Hytale aberto.

Um modelo pequeno funciona melhor com um objetivo por pedido, dimensões explícitas e materiais conhecidos. Para compor uma vila, por exemplo, informe cada construção e destino, ou use um agente capaz de dividir o pedido em etapas e chame o mesmo MCP. A contagem de materiais, as fórmulas e a geometria são calculadas no servidor.

### Enviar pedidos de dentro do jogo

No mesmo computador em que roda o servidor do mundo, inicie o agente local. Ele usa o mesmo modelo e as mesmas ferramentas do cliente de terminal.

```bash
python3 natural.py --serve
```

- **Pedido rápido** — `/obra faça uma parede de pedra de 5 blocos de largura por 3 de altura` prepara uma prévia. Confira a área no chat e use `/obraaplicar` para confirmar.
- **Pedido longo** — `/obras` abre um painel com campo multilinha, limite de 1.500 caracteres por pedido, resultado da prévia e botão **Aplicar plano**. **Alt+J** também abre o painel. Você pode mudar a combinação em **Configurações → Controles**, na seção do mod. O painel usa a interface interativa do Hytale. [Referência do campo multilinha](https://hytalemodding.dev/en/docs/official-documentation/custom-ui/type-documentation/elements/multilinetextfield)

Se faltar um detalhe, o painel mantém o pedido e mostra um campo de resposta. Para materiais, ele também mostra opções clicáveis. No chat, use `/obraresponder 2` para escolher a segunda opção ou `/obraresponder pedra` para responder por texto. Use **Escolha por mim** ou diga **qualquer bloco** para delegar a escolha. Em Aventura, o agente tenta materiais que o inventário pode pagar.

Os dois campos aceitam múltiplas linhas. Clique em **Gerar prévia** para enviar o pedido ou em **Responder** para continuar uma pergunta. Para enviar comandos com Enter, use `/obra` e `/obraresponder` no chat do jogo.

Quando a operação já foi identificada, completar o material ou as dimensões da parede reutiliza o plano interpretado e não chama o modelo. Perguntas abertas podem precisar de outra chamada, que recebe o pedido original e as respostas dadas.

Os comandos usam a mesma permissão `buildmcp.use` do MCP e vinculam o jogador ao agente local. A posição e a mira usadas para interpretar o pedido são capturadas no envio. A prévia informa o custo, os blocos afetados e o tempo do modelo. A aplicação só acontece após confirmação do jogador. Este fluxo prepara operações de blocos com prévia. As demais ferramentas continuam disponíveis pelo MCP.

No terminal do sistema, adicione `--timings` ao comando para registrar os tempos em milissegundos na saída de diagnóstico. As [medições com o cliente gráfico aberto](PERFORMANCE.md) incluem as etapas de modelo, prévia e aplicação.

### Qualquer cliente MCP

Exemplo de configuração para clientes que aceitam `mcpServers`. Use o caminho absoluto de `mcp.py`.

```json
{
  "mcpServers": {
    "mestre-de-obras": {
      "command": "python3",
      "args": ["/caminho/para/mestre-de-obras/mcp.py"]
    }
  }
}
```

| Ferramenta | O que faz |
| --- | --- |
| `context` | Lê o mundo, o modo, a posição do jogador, o vetor e a face da mira, o piso logo abaixo e a seleção do Criativo. A mira tem alcance de 32 blocos. `near_player` e `near_target` resumem os blocos mais comuns e os espaços vazios em amostras de 3×3×3. O entorno do alvo aparece quando há um bloco na mira. |
| `blocks` | Procura IDs de blocos por trecho do nome, retorna o nome de exibição quando disponível e informa se são compatíveis com o planejador. Exemplo `{"query":"basalt"}`. |
| `inspect` | Mostra os blocos mais comuns na área. |
| `plan` | Calcula as alterações, os obstáculos, o custo e a lista `missing_materials` em Aventura. Devolve um `plan_id` válido por cinco minutos, até uma nova prévia. |
| `apply` | Aplica o plano. Confere mundo, modo, blocos observados e inventário novamente. |
| `undo` | Desfaz até oito edições recentes do MCP no Criativo. O histórico fica em memória enquanto o jogador estiver vinculado. |
| `native` | Lista os comandos registrados do BuilderTools permitidos ao jogador no Criativo. Com `help:true`, mostra o uso. Exemplo `{"command":"rotate","help":true}`. |

### Operações disponíveis

- **Blocos e regiões** — `place`, `box`, `replace`, `remove`, `walls` e `remove_walls`. Para uma parede reta, use `box` com uma das dimensões horizontais igual a 1. `walls` e `remove_walls` afetam as faces laterais da área. `replace` exige `match` com o material antigo. A remoção aceita `match` opcional.
- **Geometria** — `line`, `sphere` (elipsoide se as dimensões forem diferentes), `cylinder`, `pyramid` e `box`. As formas volumétricas aceitam `hollow:true` para uma casca de um bloco.
- **Transformação** — `copy` duplica blocos sólidos. `scale` recebe o tamanho final e estica ou reduz por eixo, preservando o material e a rotação da célula amostrada. Sem `at`, o redimensionamento fica ancorado no canto mínimo e remove o excedente da origem. Com `at`, gera uma cópia redimensionada.
- **Estruturas prontas** — `cabin` com vão para porta, janelas e telhado, `tower` com ameias, `bridge` com pilares e corrimãos, e `stairs` para escadarias. Pontes e escadarias seguem o eixo +Z. Cabana, torre e ponte aceitam `accent` para o material dos detalhes.
- **Fórmulas** — `formula` ocupa células quando a expressão retorna um número menor ou igual a zero. `heightmap` preenche até a altura calculada. `x`, `y` e `z` começam em zero no canto mínimo. São aceitos números, `pi`, parênteses, `+`, `-`, `*`, `/`, `%`, `^`, `sin`, `cos`, `abs`, `sqrt`, `floor` e `ceil`.
- **Editor nativo** — o catálogo inclui seleção, clipboard, recorte, rotação, espelhamento, repetição, extrusão, máscaras, histórico nativo e comandos de prefabs e pincéis. O jogo executa com as permissões do jogador e mostra o resultado no chat. A integração abrange comandos registrados. Gestos e controles exclusivos da interface do Criativo ainda precisam de adaptação.

`from` e `to` são cantos inclusivos. `at` e `size` indicam origem e dimensões `[X,Y,Z]`. Para construções novas, omitir esses campos usa a seleção nativa, se existir, ou a origem padrão três blocos à frente no plano horizontal. Remoção e substituição exigem área explícita ou seleção nativa. Em `copy` e `scale`, indique a origem com `from/to` ou pela seleção do Criativo.

Exemplos de argumentos para `plan`

```json
{"op":"walls","at":[24,80,12],"size":[9,4,7],"block":"Rock_Stone"}
{"op":"scale","from":[24,80,12],"to":[32,83,18],"size":[14,4,7]}
{"op":"replace","from":[24,80,12],"to":[32,83,18],"match":"Soil_Dirt","block":"Rock_Stone"}
{"op":"heightmap","at":[24,80,12],"size":[20,10,12],"block":"Rock_Stone","expression":"4+2*sin(x/3)+cos(z/2)"}
```

### Túneis, cavernas e trilhos

- **`tunnel`** liga `from` a `to` pelo nível do piso livre. Use `via` para passar por até 12 pontos intermediários. O eixo é interpolado numa curva e convertido em blocos. O perfil padrão é `arched`. Use `profile:"flat"` para teto plano. `width` e `height` controlam a seção. `block` reveste paredes e teto, e `floor` coloca o piso abaixo da passagem.
- **`cave`** escava câmaras conectadas em `at/size`, em `from/to` ou na seleção do Criativo. `rooms` define a quantidade de câmaras. `cover` exige camadas sólidas sobre a cavidade, com padrão 2.
- **`railway`** coloca trilhos nativos retos, curvos e inclinados. `from`, `via` e `to` usam a altura dos trilhos. `floor` fornece material para o leito quando falta chão. `grade_run` define a distância horizontal mínima entre desníveis de um bloco. `clearance` define o espaço livre acima dos trilhos. `excavate:true` autoriza abrir passagem em blocos comuns. Com `floor` e `support_depth`, a linha também pode preencher os apoios até atingir terreno firme. Quando a inclinação ou uma curva apertada exigir uma peça que o trilho não oferece, ajuste os pontos intermediários. No cliente local, `--overwrite` autoriza a escavação do traçado.

Exemplos de argumentos para `plan`

```json
{"op":"tunnel","from":[12,70,12],"to":[32,71,26],"via":[[24,70,12]],"width":5,"height":5,"floor":"Rock_Stone_Brick"}
{"op":"cave","at":[12,54,12],"size":[24,12,14],"rooms":3,"cover":3}
{"op":"railway","from":[12,70,12],"to":[30,71,22],"via":[[30,71,12]],"floor":"Rock_Stone","grade_run":4}
```

As rotas usam coordenadas explícitas. Indique pontos intermediários para contornar obstáculos. O jogo registra a geometria dos trilhos nas pontas de cada peça. O planejador usa essas pontas para escolher a rotação e a variante. [Configuração de trilhos do Hytale](https://docs.hytale.com/api/com/hypixel/hytale/protocol/RailConfig)

### Fórmulas próprias

O jogador ou o agente pode fornecer a expressão no campo `expression` de `plan`. O servidor aceita até 160 caracteres na gramática matemática documentada em **Operações disponíveis**. As variáveis `x`, `y` e `z` são locais ao canto mínimo. Expressões inválidas ou com resultado não finito são recusadas ainda na prévia.

- `formula` coloca material nas células em que a expressão resulta em zero ou menos. Use `match:"air"` para preencher exclusivamente lacunas.
- `carve` remove blocos nas células selecionadas pela mesma regra. Use `match` para restringir a remoção a um material.
- `heightmap` lê o resultado como altura. Para enviar texto matemático exato pelo cliente local, use `--expression` com um pedido de fórmula, escavação por fórmula ou mapa de alturas.

```json
{"op":"formula","at":[20,64,20],"size":[9,9,9],"block":"Rock_Stone","match":"air","expression":"(x-4)^2+(y-4)^2+(z-4)^2-16"}
{"op":"carve","at":[20,64,20],"size":[9,9,9],"expression":"(x-4)^2+(y-4)^2+(z-4)^2-16"}
```

### Pedidos sobre o que você vê

| Pedido | Como o mod resolve |
| --- | --- |
| “Troque a madeira desse telhado por madeira escura” | Mire numa telha. `replace_roof` segue as telhas conectadas dentro do limite de busca, preservando a rotação e a variante, inclusive cantos compatíveis. Se houver mais de uma família de telhas, informe a antiga em `match` ou selecione uma área menor. Se o pedido omitir o material novo, o cliente pede essa informação. |
| “Corrija essas imperfeições nas rotações das telhas” | `align_roof` altera uma peça quando dois vizinhos opostos da mesma variante concordam na rotação. O plano informa quantas peças ficaram sem consenso. |
| “Remova um nível do chão onde estou” | `level_ground` parte do bloco sob os pés e baixa a camada de terra ou grama exposta, apenas na mesma altura e por lados conectados. Para numa borda de ar, desnível ou outro material. Se ultrapassar 16 blocos por eixo a partir do centro ou 512 células, a prévia é recusada. Para uma área retangular, use `lower_floor` com `at` e `size` de altura 1. |
| “Remova a porta na minha frente” | `remove_door` usa a porta nativa na mira. Pode mirar numa parte da porta e o jogo resolve a base. A prévia conta a porta como um bloco, com todas as suas partes. |
| “Destrua esta árvore” | Mire no tronco ou num galho. `remove_tree` procura uma base enraizada em terra, segue a madeira conectada e recolhe as folhas até quatro passos da madeira. Recusa árvores grandes demais ou ligações ambíguas detectadas. |
| “Troque os cantos dessa construção por pilastras” | `corners` pede os limites da construção ou usa a seleção do Criativo. Troca os blocos existentes nas quatro colunas externas e preserva as telhas. O cliente local sugere a pilastra de tijolos de pedra quando o pedido não especifica o material. |
| “Derrube essa parede” | `remove_wall` segue os blocos do mesmo tipo num plano vertical a partir do bloco mirado. Para controlar o alcance, passe uma área com espessura 1. |
| “Abra uma janela nesta parede” | Mire na lateral da parede, perto do centro do vão. `wall_opening` recorta 2 blocos de largura por 1 de altura por padrão. Você pode pedir “Abra uma janela de 3 por 2 nesta parede”. O recorte exige uma parede de um bloco de espessura, uma borda sólida e espaço livre atrás. |

Para editar o bloco apontado ou o piso diretamente, os comandos comuns aceitam `reference:"look"` ou `reference:"ground"`. Ao interpretar uma referência, envie `expected_anchor` com a posição retornada pelo `context`. Se a mira ou o piso mudar antes da prévia, o servidor pede uma nova consulta. Após a prévia, `apply` trabalha nas coordenadas registradas e recusa o plano se os blocos observados tiverem mudado. Obras sem referência explícita usam a origem padrão três blocos à frente no plano horizontal. A análise de paredes e telhados é limitada a 12 blocos por eixo a partir do alvo e 768 blocos conectados. Para áreas maiores ou formas ambíguas, use uma seleção ou indique os limites.


### Custos e áreas

Em **Aventura**, o mod mostra quanto cada item exige, quanto existe no inventário e quanto falta. Conta barra rápida, armazenamento, mochila e utilidades. Cada bloco novo consome um item correspondente. Blocos já iguais não custam nada. Após remover ou substituir, o mod entrega ao inventário os itens definidos pelo saque do bloco. O que não couber cai perto do jogador. A saída de `apply` mostra `recovered` para o inventário e `dropped` para o chão. Os itens recuperados ficam disponíveis para a próxima obra. A prévia pode ser aplicada depois de reabastecer se a área continuar nas mesmas condições. Edições em Aventura consultam os eventos de colocação e quebra do servidor. A quebra manual segue as regras de saque do Hytale. [API de coleta de blocos do Hytale](https://docs.hytale.com/api/com/hypixel/hytale/server/core/modules/interaction/BlockHarvestUtils)

Em **Criativo**, ferramentas do MCP e comandos nativos disponíveis operam sem custo de inventário. Use o editor nativo para estados de bloco, contêineres, blocos de múltiplas células, fluidos e outras edições que exigem a API própria do Hytale.

O planejador trabalha em seções carregadas até 128 blocos do jogador por eixo, com até 32.768 células examinadas por região e 8.192 alterações por aplicação. Por padrão, obstáculos barram o plano inteiro. Passe `overwrite:true` para permitir sobreposição deliberada onde a operação aceita o campo.

## Compilar

São necessários JDK 25, Python 3 e o `HytaleServer.jar` da versão 0.8.3. O script de build usa o compilador do JDK e empacota o plugin sem baixar bibliotecas.

```bash
export HYTALE_SERVER_JAR="/caminho/para/HytaleServer.jar"
scripts/build.sh
```

Também há um projeto Gradle para `./gradlew build`. A ponte segue [MCP tools por stdio](https://modelcontextprotocol.io/specification/2025-06-18/server/tools). A API Java usada é a da instalação local. [Referência oficial do Hytale](https://docs.hytale.com/)
