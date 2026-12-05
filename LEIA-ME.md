# Rota Varredor (app web instalável)

App para quem faz varrição manual de sarjetas. Ele mostra a rota completa do setor: sai de onde você pega o carrinho, passa por todos os trechos e volta para entregar o carrinho, com o menor esforço possível.

## Como colocar no ar (uma vez só, grátis, pelo GitHub)

1. No seu repositório `Rota-Varredor`, crie uma pasta chamada `docs` e envie para ela **todos os arquivos desta pasta**, mantendo as subpastas `icons/` e `img/`.
2. No GitHub, abra **Settings → Pages**. Em *Source*, escolha **Deploy from a branch**, depois **main** e a pasta **/docs**, e salve.
3. Em 1 a 2 minutos o app fica disponível em `https://SEU-USUARIO.github.io/Rota-Varredor/`.

## Como instalar no celular (cada trabalhador)

1. Abra o link acima no **Chrome** do Android.
2. Toque nos **⋮** e depois em **Instalar app** (ou **Adicionar à tela inicial**).
3. Quando o app pedir a localização, toque em **Permitir**.

No iPhone, abra o link no Safari, toque em **Compartilhar** e depois em **Adicionar à Tela de Início**.

Se quiser um **APK** para a Play Store, entre em pwabuilder.com, cole o link do app e escolha **Android**. O site gera o pacote a partir deste app.

## Como usar

- **Hoje**: mostra quais setores têm varrição no dia (0091 é na 4ª e no sábado; 0033 é na 2ª e na 5ª, sempre à tarde).
- **Montar trechos** (só uma vez por setor): olhe a folha da Prefeitura e toque no começo e no fim de cada rua azul. O app acha o nome da rua e segue o desenho dela. Escolha "2 lados" (as duas sarjetas) ou "1 lado".
- **Carrinho**: quando estiver no carrinho, toque em **Estou no carrinho agora** para o app saber o ponto exato. Se você entrega o carrinho em outro lugar, dá para marcar esse ponto também.
- **Começar varrição**: o app mostra a rua, de que lado fica a sarjeta e uma seta indicando o sentido. Pelo GPS ele sabe quando você chegou ao começo da rua e quando terminou cada lado, e vibra se você sair da rota. No fim, mostra o caminho de volta até o carrinho.
- **Passar para os colegas**: em **Mais**, use **Compartilhar** para mandar o setor pronto pelo WhatsApp. O colega usa **Importar** e fica com a mesma rota.

## Como a rota é calculada

- O app junta os trechos para você andar o mínimo possível sem varrer, empurrando 9 a 10 kg de carrinho, pá e vassouras.
- Cada lado de rua é uma passada. Normalmente você sobe por uma sarjeta e desce pela outra, voltando ao mesmo ponto.
- O app consulta a altitude das ruas e, quando dá para escolher, deixa as subidas para os trechos curtos e evita andar morro acima de vazio.
- Se aparecer uma rua bloqueada, toque em **Pular** e informe o motivo. **Refazer rota** recalcula o caminho a partir de onde você está.

Todos os dados ficam guardados no próprio celular. O mapa usa o OpenStreetMap e precisa de internet para montar os trechos. Depois disso, as partes do mapa que você já viu ficam salvas e funcionam mesmo com sinal fraco.
