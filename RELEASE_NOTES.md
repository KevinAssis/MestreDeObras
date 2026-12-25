## Mestre de Obras 0.4.1

Compatível com Hytale 0.8.3 e Java 25. Atualize o JAR e reinicie o agente com o `natural.py` novo. O ZIP inclui o JAR, os scripts e o README em português e inglês.

- O painel mostra opções de material em botões e permite responder no mesmo pedido.
- `/obraresponder` continua o pedido pelo chat com um número ou texto.
- Escolher um material ou completar as dimensões de uma parede não chama o modelo novamente.
- **Escolha por mim** e pedidos como **qualquer bloco** delegam o material ao agente.
- Perguntas abertas preservam o pedido original e as respostas já dadas.

### English

Supports Hytale 0.8.3 and Java 25. Replace the JAR and restart the agent with the new `natural.py`. The ZIP includes the JAR, scripts, and both language editions of the README.

- The panel displays clickable material choices and accepts follow-up answers in the same request.
- `/obraresponder` accepts an option number or a text answer in chat.
- Selecting a material or completing wall dimensions uses the interpreted plan without another model call.
- **Escolha por mim** (Choose for me) and **qualquer bloco** (any block) let the agent pick a material. In Adventure, it tries options the inventory can afford.
- Open-ended follow-ups include the original request and prior answers.
