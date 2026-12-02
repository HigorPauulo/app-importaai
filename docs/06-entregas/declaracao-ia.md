# Declaração de uso de inteligência artificial

Registro do uso de ferramentas de IA, conforme a §9.1 do Norteador. Mantido ao longo do semestre e consolidado no relatório final da N2.

---

## Ferramenta

**Claude (Claude Code)**, da Anthropic, usado como assistente em linha de comando e integrado ao Figma.

**Codex**, da OpenAI, usado como assistente de análise, implementação e verificação da integração entre o aplicativo e a API.

## Finalidades

| Período | Finalidade | Material | Revisão da equipe |
|---|---|---|---|
| Semanas 6 a 9 | Redação e revisão da especificação | Visão, requisitos, regras, backlog | Conteúdo revisado; decisões de escopo tomadas pela equipe |
| Semanas 6 a 9 | Modelagem de dados, arquitetura e levantamento de alternativas | Modelo de dados, arquitetura, ADRs | Decisões aprovadas pela equipe |
| Semana 9 | Construção das telas do protótipo a partir do design system | Protótipo, usabilidade | Revisão visual tela a tela |
| Semana 9 | Redação dos casos de teste e da rastreabilidade | Plano de testes, rastreabilidade | Casos conferidos contra os requisitos |
| Semana 9 | Proposta das regras de versionamento, do CI e da configuração do assistente | `CONTRIBUTING.md`, `CLAUDE.md`, `.github/`, `.claude/` | Regras revisadas e aprovadas pela equipe no PR |
| a partir do Ciclo 1 | Apoio à codificação | `app/`, `api/` | a registrar por ciclo |
| Semana 18 | Codex auxiliou na correção da ordem de envio das exclusões offline e nos testes do CT-64 | Sincronização da API, lotes do app e testes de regressão | Testes locais executados. Revisão da equipe pendente. |
| Semana 18 | Revisão do PR das telas e construção da integração com a API e o PostgreSQL | Sessão, sincronização, câmbio, rastreio simulado, administração, lembretes, Compose e tela de teste local | Validação automatizada e revisão do integrante na branch de integração |
| Semana 18 | Codex auxiliou na correção do reenvio após perda da resposta e nos testes do CT-63 | Fila SQLite, processamento da API e testes de regressão | Testes locais executados. Revisão da equipe pendente. |
| Semana 18 | Codex auxiliou no rastreio real, alertas, refinamento das ofertas com referência do Figma e identidade no login | API, app, testes e [histórico da entrega](rastreio-ofertas.md) | Testes locais e revisão visual no emulador |
| Etapa atual, sem data informada | Codex (OpenAI): auditoria dos CTs, elaboração dos testes de CT-05, CT-35, CT-44 e do limite de 24 horas, correção do CT-35 após revisão e atualização da rastreabilidade e do README | `api/src/test/`, `app/src/features/ofertas/domain/costEstimator.test.ts`, `docs/05-qualidade/`, `README.md` | Revisão do Alex após a correção do CT-35 |
| Semana 18 | Claude Code auditou o projeto antes do fechamento: gates da API com PostgreSQL efêmero e do app, revisão dos PRs #22 a #29 e ajuste do gate local da API | Relatório de auditoria, reviews dos PRs e `CLAUDE.md` e template de PR (#30) | Cada review e cada merge foi decidido e executado pelo integrante; achados conferidos nos logs dos testes |

## Responsabilidade

A equipe é responsável por todo o conteúdo entregue e demonstra, na arguição, domínio sobre toda a documentação e todo o código. Nada produzido com apoio de IA foi versionado sem leitura e aprovação de um integrante.
