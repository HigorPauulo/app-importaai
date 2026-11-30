# ADR-011 · Cobertura do câmbio

**Status** · Adotada na integração em 30/11/2026. Revisão da equipe pendente.

## Contexto

O [ADR-006](adr-006-fonte-de-cotacao.md) prevê USD, EUR e CNY. Na validação, o conjunto de dados PTAX forneceu boletins de USD e EUR e retornou uma lista vazia para CNY. A AwesomeAPI forneceu CNY/BRL na consulta atual e na histórica.

## Decisão

Consultar a cotação de venda do boletim de fechamento PTAX para USD e EUR. Consultar a cotação de venda da AwesomeAPI para CNY. As duas fontes implementam `ExchangeRateSource` e retornam a data efetiva da cotação. Essa data é preservada quando a consulta usa um dia anterior. A cotação manual continua tendo prioridade sobre a automática da mesma data no app.

## Alternativas consideradas

- Usar PTAX para as três moedas deixaria as compras em CNY sem conversão automática.
- Usar apenas a AwesomeAPI deixaria as três moedas dependentes da mesma integração.

## Consequências

O comprador recebe cotações das três moedas na mesma resposta de sincronização. A aplicação usa o último boletim disponível de USD e EUR e informa quando está desatualizado.

[Dados abertos do Banco Central](https://dadosabertos.bcb.gov.br/dataset/taxas-de-cambio-todos-os-boletins-diarios) · [Documentação da AwesomeAPI](https://docs.awesomeapi.com.br/api-de-moedas)
