# Desempenho com o cliente aberto

Teste local em 25 de dezembro de 2026 com o Hytale 0.8.3, o Mestre de Obras 0.4.0 e o Qwen2.5-Coder 1,5B em GGUF com quatro threads na CPU. O computador tinha Ryzen 5 8500G e Radeon RX 9060 XT. O cliente rodava a 2560×1440, com escala de renderização de 80% e limite configurado em 180 FPS.

O jogador ficou parado num mundo single-player separado, em Criativo, enquanto o modelo e o jogo funcionavam juntos. Cada execução buscou o contexto do jogador, traduziu o pedido, consultou os materiais, gerou uma prévia, conferiu as coordenadas e aplicou a obra.

| Ordem | Blocos alterados | Modelo | Prévia | Aplicação | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| Parede | 60 | 3.002 ms | 61 ms | 121 ms | 3.425 ms |
| Esfera oca | 278 | 3.773 ms | 61 ms | 121 ms | 4.136 ms |
| Torre | 456 | 3.422 ms | 121 ms | 121 ms | 3.784 ms |
| Caixa | 2.160 | 3.161 ms | 61 ms | 121 ms | 3.584 ms |

Prévia e aplicação são tempos de ida e volta pelo MCP local. O total também inclui a leitura do contexto e a consulta de materiais. Pelo painel, uma parede de 15 blocos levou 2.972 ms no modelo e 3.154 ms da leitura do pedido pelo agente até a preparação da prévia. Pelo chat, um pedido de um bloco levou 2.941 ms no modelo e 3.122 ms até a prévia.

A mediana do contador do cliente foi de 183 FPS antes, durante e depois da inferência. As amostras foram de 183–184 FPS antes (seis), 144–184 FPS durante (nove) e 138–183 FPS depois (cinco). O contador foi lido em capturas espaçadas. Esses números descrevem uma cena curta com câmera parada e têm resolução insuficiente para medir o tempo de cada quadro ou caracterizar as travadas mais breves.
