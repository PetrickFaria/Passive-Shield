# Passive Shield

Passive Shield transforma o escudo da mão secundária em uma reserva de proteção
passiva no Minecraft Java 1.19.2 com Forge 43.5.0. Instale o mesmo JAR no cliente
e no servidor dedicado.

| Nível | Escudo | Pontos | Corações |
| --- | --- | ---: | ---: |
| 1 | Madeira (vanilla) | 7 | 3,5 |
| 2 | Pedra | 14 | 7 |
| 3 | Ferro | 21 | 10,5 |
| 4 | Ouro | 28 | 14 |
| 5 | Esmeralda | 35 | 17,5 |
| 6 | Diamante | 42 | 21 |
| 7 | Netherita | 49 | 24,5 |

Equipe um escudo na mão secundária para carregar a barra de proteção. Após um
dano compatível, o carregamento aguarda 100 ticks se houver carga restante ou
300 ticks se a barra ficar vazia. Uma carga completa leva mais 200 ticks. O
escudo absorve dano bruto, e o excedente segue o processamento de armaduras,
encantamentos, efeitos e corações de absorção do Minecraft.

O jogador conserva a proporção de carga e o tempo de espera ao trocar de
escudo. Durante a sessão, os ticks de espera também transcorrem com a mão
secundária vazia. A carga só regenera com um escudo equipado. O estado salvo
mantém a carga e a espera restante entre sessões, e a morte zera ambos.

As receitas de Madeira a Diamante usam o formato original do escudo, com
uma barra de ferro no centro da primeira linha e seis unidades do material
do nível. Para Netherita, combine o Escudo de Diamante e uma barra de
netherita na bancada de ferraria. A transformação preserva os dados do item.
As receitas são desbloqueadas ao obter o material principal do nível.

Uma absorção positiva levanta o escudo por 10 ticks na renderização em
terceira pessoa, inclusive para outros jogadores. Absorções consecutivas
reiniciam essa duração. A mão secundária permanece na pose normal em primeira
pessoa, e o uso legítimo de itens tem prioridade sobre a pose do escudo.
Atualize cliente e servidor juntos para usar o novo protocolo de rede.

Os ícones dos seis escudos de material reutilizam a textura do escudo de
madeira carregada pelo jogo. Apenas os seis tons opacos das tábuas recebem
outras cores na interface. A textura usada nas mãos e no mundo segue o
modelo 3D já existente.

A HUD usa preenchimento azul e um contorno escuro. A borda interna segue o
material do escudo na mão secundária e permanece visível com a barra vazia.

A configuração de regras fica em
`<mundo>/serverconfig/passiveshield-server.toml`. A visibilidade e os
deslocamentos da barra ficam em `config/passiveshield-client.toml`. As opções
`tier1` a `tier7` correspondem às posições da nova progressão, e valores
personalizados já salvos continuam associados ao número do nível.

## Desenvolvimento

Use Java 17 no checkout existente. O Gradle Wrapper valida a distribuição
Gradle 8.8 por SHA-256.

```sh
./gradlew build gameTestClasses
./gradlew runClient
```

Para executar os testes de integração, registre a aceitação da EULA
do Minecraft em `run-gametest/eula.txt` e rode `./gradlew runGameTestServer`.
Esse processo inicializa um servidor Forge dedicado, carrega o mod e executa
a suíte de GameTests. Para iniciar o servidor de desenvolvimento interativo,
use `./gradlew runServer` após configurar a EULA em `run/eula.txt`.

Os testes de unidade cobrem tempos e cálculos de proteção. No cliente,
valide a HUD com vida extra, armadura, montaria, oxigênio e diferentes escalas
de interface. Confira o inventário, a aba criativa e cada modelo em primeira
e terceira pessoa. Em um servidor dedicado, reconecte durante a espera, altere
de dimensão e morra com um escudo equipado para conferir a sincronização.

A compilação gera `build/libs/passiveshield-1.1.2.jar`. O workflow **Build and test** envia o
JAR, o SHA-256 e as capturas do teste visual como artefatos. Após aprovar os
resultados, execute **Publish release** em `main` com o ID da execução aprovada.
O workflow publica o mesmo artefato em `v1.1.2` sem recompilar o mod.
