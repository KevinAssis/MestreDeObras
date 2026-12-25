## Mestre de Obras 0.4.0

Compatível com Hytale 0.8.3 e Java 25.

- `/obra <texto>` envia um pedido ao agente local e `/obraaplicar` confirma a prévia.
- `/obras` e **Alt+J** abrem o painel com texto multilinha, prévia de custos e confirmação. A combinação pode ser remapeada nas configurações de controles do Hytale.
- `python3 natural.py --serve` atende os pedidos do jogo com o modelo local.
- O cliente exibe os tempos do modelo e da prévia. O terminal também aceita `--timings`.
- A comunicação por arquivos funciona entre o Hytale no Flatpak e o agente fora dele.
