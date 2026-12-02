# Entrega de rastreio, ofertas e sincronização

## O que foi concluído

- O backend registra os códigos na 17TRACK e importa o histórico com as datas originais. O recebimento pelos Correios do Brasil marca a transição para trânsito nacional. Qualquer movimentação reinicia a contagem de 15 dias de inatividade.
- A recusa de importação aparece em uma seção e um filtro próprios, com a tag vermelha **Não autorizada**. O alerta na aba **Alertas** é registrado uma vez por ocorrência e abre o rastreio.
- As ofertas do mesmo produto são reunidas na comparação. A tabela mostra preço e frete antes dos impostos quando faltam dados fiscais ou de câmbio. O menu do produto permite excluir o conjunto preservando compras vinculadas.
- O painel **Câmbio → Parâmetros fiscais** oferece um preenchimento para o Remessa Conforme. A versão de demonstração para Goiás foi publicada no banco local, com alíquota federal de 0% até US$ 50, 60% acima com dedução de US$ 30 e ICMS de 17%. Cada ambiente publica a própria versão.
- A sincronização preserva edições pendentes após perda de resposta e processa exclusões antes de reutilizar códigos. A marca do contêiner aparece na tela de login.

## Alterações por commit

| Commit na entrega | Alteração |
|---|---|
| `df6d9b4` | Reúne cadastros separados do mesmo produto na lista e na comparação, preservando variantes com nomes diferentes. |
| `df946e8` | Diferencia grupo incompleto, produto indisponível, falta de cotação e falta de parâmetros fiscais. |
| `1f3dfc7` | Compara preço e frete mesmo sem estimativa fiscal. Calcula a diferença quando as ofertas usam a mesma moeda. |
| `7c27142` | Exclui todas as ofertas de um conjunto em uma transação SQLite e preserva compras vinculadas. |
| `8c97221` | Integra a 17TRACK para registro e consulta de códigos e importação de eventos com datas originais. |
| `81f0e53` | Usa a movimentação mais recente para calcular inatividade, inclusive eventos sem etapa reconhecida, e retira do feed avisos de parada superados. |
| `bbacfc1` | Reorganiza Câmbio e impostos e oferece preenchimento dos parâmetros federais vigentes do Remessa Conforme. |
| `ff190f8` | Alinha o comparativo ao Figma, reaproveita a tabela quando só há subtotal e organiza a exclusão no menu do produto. |
| `11088c6` | Muda para trânsito nacional a partir do recebimento pelos Correios do Brasil e preserva essa transição em atualizações posteriores. |
| `21957c8` | Adiciona a situação de importação recusada, a seção, a tag vermelha e a migração do cache SQLite. |
| `7ab12f0` | Coloca Recusadas entre Entregues e Arquivadas, move a seção para o fim e cria um alerta por recusa. |
| `4e309df` | Usa a arte do contêiner como marca na tela de login e ajusta o espaçamento do formulário. |
| `f244d6a` | Integra o CT-63. Mantém a identidade da mutação durante o reenvio e protege alterações feitas enquanto a confirmação está em trânsito. |
| `41f19ac` | Integra o CT-64. Envia exclusões antes das criações e tenta novamente exclusões de pais ainda em uso depois que seus filhos mudam de vínculo. |
| `46e2cba` | Aplica a mesma regra de mutação pendente à exclusão conjunta das ofertas. |

O Ship24 foi avaliado no commit experimental `89ad74e`. A conta de teste encontrou um bloqueio de acesso à API. A entrega usa a 17TRACK, que foi validada com encomendas reais.

## Validação

- App Android com 113 testes automatizados, TypeScript e lint. A exportação Android incluiu a imagem do login.
- API com 7 testes aprovados em Java 21 e PostgreSQL 18 descartável, incluindo os dois casos offline e a transição de situação pelo histórico.
- Emulador com comparação de ofertas reais, impostos de Goiás, trânsito nacional, tag de recusa e alerta com ação **Ver rastreio**.
- O visual do novo login em aparelho físico e o push remoto com o app fechado ficam pendentes. O alerta de recusa é entregue pela sincronização e aparece no feed do app.
- A configuração local e as credenciais ficam fora do Git. Para ativar o rastreio em outro ambiente, siga o [README](../../README.md#rastreio-real-com-17track).
