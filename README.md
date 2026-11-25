# PokeIdle Deck para Android (port)

Porte para Android do [PokeIdleMulti](https://github.com/artbruno35/PokeIdleMulti) (o PokeIdle Deck do Windows): 4 contas do
[pokeidle.io](https://pokeidle.io/app) em um app só, cada uma com login separado.

> Projeto de fã, não oficial. Use por sua conta e respeite as regras do jogo (4 contas no máximo).
> **Este código ainda não foi compilado nem testado em um aparelho.** Se o build falhar ou algo se comportar
> estranho, mande o erro/print para corrigir.

## O que já tem

| Função | Como ficou no Android |
|---|---|
| 4 contas, cada uma com perfil próprio (login/cookies separados) | Sim, pelos perfis do Android System WebView (precisa da versão 110+) |
| Grade 2×2 ou uma conta ampliada | Sim (botão ⛶ no cabeçalho da conta; botão Voltar desampliar) |
| OFF liga/desliga conta, ⟳ recarregar, renomear, recarregar limpo, apagar dados da conta | Sim (toque no nome da conta para o menu) |
| 🛒 Recompra de pokebolas, revives e poções | Sim, usa o mesmo `recompra.js` do deck do Windows, sem mudança |
| ⚡ ULTRA (Modo ULTRA Economia do jogo) em todas as contas | Sim |
| ⇄ Eco de cliques entre as contas | Sim |
| Limite de FPS do jogo | Sim (botão FPS) |
| Largura de desenho do jogo na grade (para caber 4 contas) | Sim (− Largura +) |
| Manter a tela ligada e o app vivo em segundo plano | Parcial (veja "Segundo plano") |

## O que não veio (ainda)

- **Lives da Twitch/Kick**, resgate de pontos e baú de bônus. No Windows isso usa várias janelas de navegador
  escondidas e o controle fino do WebView2, que não existe no Android. É a parte mais difícil de portar.
- **Fila de PvP** (`pvp.js`) e **guarda do bônus**: dependem das lives / de mais telas. Dá para portar depois.
- **Extensões** (Rotom Sniper etc.): o WebView do Android não roda extensões do Chrome.
- **Voto no IdleHub**, **diagnóstico** e **menos animações** (o Android não tem o equivalente exato).

## Como gerar o APK (sem instalar nada no PC)

1. Crie uma conta no [GitHub](https://github.com) (se ainda não tiver) e um repositório novo (privado serve).
2. Envie todos os arquivos desta pasta para o repositório (no site: **Add file → Upload files**, arraste tudo,
   incluindo a pasta oculta `.github`).
3. Abra a aba **Actions**. O workflow **Build APK** roda sozinho (ou clique em **Run workflow**). Leva uns 5 minutos.
4. Quando ficar verde, abra a execução e baixe o arquivo **PokeIdleDeck-apk** (um .zip). Dentro dele está o `app-debug.apk`.
5. Passe o `.apk` para o celular e abra. O Android vai pedir para permitir instalar de "fontes desconhecidas".

Se o passo 3 ficar vermelho, abra o log do passo "Compilar o APK" e me mande o erro.

(Quem tem o Android Studio: abra esta pasta e use **Build → Build APK(s)**.)

## Primeiros passos no celular

1. Abra o app (deixe o celular **deitado**: a grade 2×2 fica bem melhor).
2. Entre em cada conta. O login com Google costuma ser bloqueado em navegador embutido: use e-mail e senha.
3. Se as 4 contas ficaram pequenas demais, ajuste **− Largura +** (menor número = jogo maior e mais "mobile").
   Para jogar uma conta, toque no **⛶** dela.
4. **🛒** em cada conta abre a recompra. Os valores de fábrica são pequenos; confira antes de ligar. Ela gasta ouro de verdade.
5. **⚡ ULTRA** liga o modo de economia do jogo em todas as contas (bom para bateria e calor).

## Segundo plano (importante)

O Android pausa páginas web quando o app não está na tela. O app faz o possível (serviço em primeiro plano com
notificação, wake lock, prioridade alta do processo da página), mas fabricantes como Xiaomi, Samsung e Motorola
são agressivos. Para rodar farm de verdade:

- Deixe o app **na frente, com a tela ligada** (o botão ☀ Tela mantém a tela acesa) e o aparelho carregando.
- Em Configurações → Apps → PokeIdle Deck → Bateria, escolha **Sem restrições**.
- Use o ⚡ ULTRA e, se esquentar, o botão **FPS** (30 ou 15).

### Botão ♪ Fundo

Liga um tom grave quase inaudível dentro de cada página (como se ela estivesse tocando som). O Chromium não pausa
nem reduz o ritmo de páginas que tocam áudio, então a recompra e o jogo seguem rodando com a tela bloqueada. Não
pede foco de áudio, então não interrompe YouTube Music/Spotify. Na primeira abertura o app pede para ficar sem
restrição de bateria: aceite. Ainda não foi testado em aparelho; se a tela bloqueada continuar pausando o jogo, me avise o modelo do celular.

### Extensões (botão Extensões)

Instala extensões do Chrome que só mexem na página do jogo (scripts de página). O app baixa a extensão da loja do
Google direto no celular (nada dela fica neste repositório) e injeta nas 4 contas. Cole o link da Chrome Web Store ou o ID
de 32 letras e toque em Instalar; depois confirme para ativar. Funciona com o **/hunt for PokeIdle**
(ID `mhnplloljgchpfpcpbhmcokmnefodjnh`). Extensão solta (fora da loja)? Use **Instalar de um arquivo .zip** e escolha o zip no celular.

Extensões que usam `chrome.*` (armazenamento, mensagens, processo em segundo plano e botão na barra, como o
PokeIdle Opportunity Hunter) têm suporte **experimental**: o app simula o `chrome.storage`, as mensagens e as abas (as 4 contas
fazem o papel de 4 abas), roda o `background.js` num WebView escondido e abre o painel da extensão numa janela (botão **Painel**).
Só uma extensão desse tipo por vez.

## Onde está cada coisa

| Arquivo | O quê |
|---|---|
| `MainActivity.kt` | A tela, a barra de cima, o eco, o ULTRA |
| `AccountView.kt` | Uma conta: o cabeçalho e o WebView com perfil próprio |
| `DeckGrid.kt` | A grade 2×2 / conta ampliada |
| `RestockDialog.kt` | A janela da recompra |
| `Config.kt` | As configurações salvas (o equivalente do `deck.json`) |
| `KeepAliveService.kt` | O serviço que mantém o app vivo |
| `assets/recompra.js` | A recompra, copiada do deck do Windows |
| `assets/echo_*.js`, `assets/frame_limit.js` | Eco e limite de FPS, portados do deck |

## Licença

MIT, como o projeto original (veja `LICENSE`).
