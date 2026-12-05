# Importa Aí

![Disciplina](https://img.shields.io/badge/ADS1253-PUC%20Goi%C3%A1s-1F3864) ![Semestre](https://img.shields.io/badge/semestre-2026%2F2-4B5563) ![App](https://img.shields.io/badge/app-React%20Native%20%2B%20Expo-0D6EFD) ![API](https://img.shields.io/badge/API-Spring%20Boot%20%2B%20PostgreSQL-2EA145)

Aplicativo Android para quem compra no exterior: **estima o custo final antes da compra** e **acompanha a encomenda depois dela**, avisando a tempo de pagar a taxa, reclamar de um atraso ou investigar um pacote parado, inclusive sem internet.

---

## O que faz

| Antes da compra | Depois da compra |
|---|---|
| Registra ofertas de lojas diferentes | Importa o rastreio automaticamente |
| Calcula o custo final: preço, frete, câmbio e imposto | Mostra onde cada pacote está e o que exige atenção |
| Compara ofertas do mesmo produto e aponta a mais barata | Avisa de taxa, atraso, pacote parado e prazo de reclamação |
| Transforma a oferta escolhida em compra | Consolida gastos, impostos e pontualidade das lojas |

Depois do primeiro acesso, o comprador pode consultar, simular e cadastrar sem conexão. As alterações sincronizam quando a rede volta. O perfil de administrador cuida de contas, câmbio, parâmetros fiscais e da integração, com o acervo dos compradores protegido.

## Como funciona

| Parte | Tecnologia |
|---|---|
| App | React Native, Expo e TypeScript, com SQLite no aparelho |
| API | Java 21 e Spring Boot 4, com JDBC, DAOs e PostgreSQL 18 |
| Integrações | Rastreio simulado, câmbio real e lembretes nativos de taxa |

O app lê e grava primeiro no aparelho e sincroniza com a API em segundo plano. A API importa o rastreio, calcula a situação das compras e dispara os alertas. Detalhes na [arquitetura](docs/02-arquitetura/visao-geral.md).

## Estrutura

```
app/          aplicativo (Expo)
api/          serviço (Spring Boot)
docs/         documentação
compose.yml   API e PostgreSQL para desenvolvimento
```

## Como rodar

### macOS: Docker e emulador do Android Studio

Use Docker Desktop para Mac com contêineres Linux, Node 24, Java 21 e Android Studio com o Android SDK. No Terminal, na raiz do repositório, crie os arquivos de ambiente somente se ainda não existirem. Preencha `POSTGRES_PASSWORD` e `IMPORTAAI_JWT_SECRET` em `.env`; o segredo do JWT precisa ter pelo menos 32 bytes. Para criar a primeira conta administrativa, preencha `IMPORTAAI_ADMIN_EMAIL` e `IMPORTAAI_ADMIN_PASSWORD` antes de iniciar a API.

```sh
if [ ! -f .env ]; then cp .env.example .env; fi
docker compose up --build -d
docker compose ps
curl --fail --silent --show-error http://localhost:8080/api/v1/health
```

Abra o emulador Android pelo **Device Manager** no Android Studio. Crie `app/.env` a partir do exemplo apenas se ainda não existir e use `10.0.2.2` para acessar a porta publicada no computador a partir do emulador. Se mudar `IMPORTAAI_API_PORT` no Compose, ajuste a porta em `app/.env` e reinicie o Expo.

```sh
if [ ! -f app/.env ]; then cp app/.env.example app/.env; fi
cd app
npm ci
npm run android
```

Para usar o Expo Go no emulador com um SDK compatível, rode `npx expo start --android` dentro de `app/`. Na tela **Entrar**, abra **Teste de conexão** e toque em **Testar conexão**. Para exercitar a falha de conexão, volte à raiz do repositório, pare e inicie novamente a API:

```sh
docker compose stop api
docker compose up -d api
```

Os equivalentes para os comandos exclusivos do bloco Windows abaixo são:

| Windows PowerShell | Terminal do macOS |
|---|---|
| `Invoke-RestMethod http://localhost:8080/api/v1/health` | `curl --fail --silent --show-error http://localhost:8080/api/v1/health` |
| `Set-Location app` | `cd app` |
| `.\mvnw.cmd spring-boot:run` | `sh ./mvnw spring-boot:run` |

Os comandos `adb` mais adiante também funcionam no Terminal do macOS sem alterações.

### Windows: Docker e emulador do Android Studio

Use Docker Desktop com contêineres Linux, Node 24, Java 21 e Android Studio com o Android SDK. Na raiz do repositório, copie `.env.example` para `.env` se o arquivo ainda não existir. Preencha `POSTGRES_PASSWORD` e `IMPORTAAI_JWT_SECRET` com valores próprios. O segredo do JWT precisa ter pelo menos 32 bytes. Para criar a primeira conta administrativa, preencha `IMPORTAAI_ADMIN_EMAIL` e `IMPORTAAI_ADMIN_PASSWORD` antes de iniciar a API.

```powershell
docker compose up --build -d
docker compose ps
Invoke-RestMethod http://localhost:8080/api/v1/health
```

O Compose espera o PostgreSQL aceitar conexões antes de iniciar a API. O Flyway cria o esquema na primeira inicialização. Se o comando de saúde falhar durante a subida, acompanhe `docker compose logs -f api` e repita quando a API terminar de iniciar. A resposta esperada é `{"status":"UP"}`.

Abra o emulador pelo **Device Manager** no Android Studio. Na raiz do repositório, copie `app/.env.example` para `app/.env` se necessário. O endereço `http://10.0.2.2:8080/api/v1` aponta para a porta publicada no computador a partir do emulador. Se mudar `IMPORTAAI_API_PORT` no Compose, ajuste a porta em `app/.env` e reinicie o Expo.

```powershell
Set-Location app
npm ci
npm run android
```

Para usar o Expo Go no emulador com um SDK compatível, rode `npx expo start --android` no lugar de `npm run android`. Para compilar o Android no Windows, prefira um checkout com caminho curto, como `C:\dev\iai`, caso o Ninja indique que um caminho ultrapassou 260 caracteres.

Na tela **Entrar**, abra **Teste de conexão** e toque em **Testar conexão**. A tela usa o visual da T01 do PR #6 e consulta `GET /health` pelo mesmo cliente HTTP do login. A confirmação **API conectada** indica que o emulador alcançou o servidor. Volte e toque em **Criar conta** para verificar também o cadastro no PostgreSQL.

Para exercitar a falha de conexão, execute `docker compose stop api` na raiz e repita o teste. Suba de novo com `docker compose up -d api`. Os dados do banco ficam no volume do Compose.

### API fora do Docker e APK

Para executar a API no computador com o PostgreSQL do Compose, suba apenas o banco com `docker compose up -d db` e rode `.\mvnw.cmd spring-boot:run` dentro de `api/`. Em Linux ou macOS, use `sh ./mvnw spring-boot:run`. Para usar outro PostgreSQL 18, informe a conexão com `IMPORTAAI_DB_URL`, `POSTGRES_USER` e `POSTGRES_PASSWORD`.

Para gerar o APK com a infraestrutura Expo, configure `EXPO_PUBLIC_API_URL` no ambiente do build com a URL HTTPS da API e execute `npx eas-cli build --platform android --profile preview` dentro de `app/`.

Para testar por USB um APK de laboratório compilado com `http://127.0.0.1:8080/api/v1`, deixe a API na porta 8080 e conecte o Android com depuração USB ativa. Execute os comandos na raiz do repositório, com o `adb` do Android SDK no PATH.

```powershell
adb reverse tcp:8080 tcp:8080
adb install -r app/android/app/build/outputs/apk/debug/app-debug.apk
```

### Roteiro de demonstração

1. Entre como administrador e publique os parâmetros de teste para a simulação. O Banco Central fornece as cotações de USD e EUR, e a AwesomeAPI fornece CNY. Também é possível gravar uma cotação manual.
2. Crie uma conta compradora. Em **Perfil → Minhas lojas**, cadastre uma loja e faça uma compra ou converta uma oferta.
3. Com a conta já autenticada, ative o modo avião e registre outra compra. Reconecte, confira a sincronização no Perfil e abra a mesma conta em outro aparelho.
4. Para demonstrar o rastreio simulado, inicie a API com `IMPORTAAI_TRACKING_SIMULATED=true` e use `IMPORTAAI01` para taxa a registrar, `IMPORTAAI02` para trânsito ou `IMPORTAAI03` para entrega. A rotina roda a cada 20 minutos. Para uma sessão de demonstração, use `IMPORTAAI_TRACKING_INTERVAL=5000` antes de iniciar a API. Depois que a compra chegar ao servidor, aguarde a consulta e toque em **Perfil → Sincronizar agora**.
5. Ative os lembretes em **Perfil**. Registre valor e vencimento da taxa na compra. O app agenda os avisos de 5 dias, 2 dias e do vencimento no aparelho.

Os alertas do servidor aparecem na aba **Alertas** após a sincronização. O envio remoto pelo serviço de push da Expo ainda está pendente.

### Rastreio real com 17TRACK

No `.env` da raiz, defina `IMPORTAAI_TRACKING_PROVIDER=17track` e `IMPORTAAI_TRACKING_17TRACK_API_KEY` com a chave do painel da 17TRACK. Execute `docker compose up -d --build api`.

Cadastre as compras com os códigos reais e sincronize. A primeira consulta registra o código na 17TRACK, se necessário, e as seguintes importam o histórico disponibilizado. Para a demonstração, use `IMPORTAAI_TRACKING_INTERVAL=60000` para consultar a cada minuto. Depois que a transportadora devolver os eventos, use **Perfil → Sincronizar agora** para atualizar a linha do tempo. Para retornar ao simulador, deixe o provedor vazio e defina `IMPORTAAI_TRACKING_SIMULATED=true`.

### Testes

- App, em `app/`: `npm run lint -- --max-warnings=0`, `npx tsc --noEmit` e `npm test -- --ci`.
- API, em `api/`: `sh ./mvnw verify` ou `.\mvnw.cmd verify`. Para rodar o teste HTTP, configure `IMPORTAAI_E2E_DB`, `IMPORTAAI_E2E_USER` e `IMPORTAAI_E2E_PASSWORD` com um banco vazio de testes. A CI fornece um PostgreSQL efêmero.

## Documentação

| Para | Leia |
|---|---|
| Entender o produto | [Visão](docs/01-produto/visao.md) · [Requisitos](docs/01-produto/requisitos.md) · [Regras de negócio](docs/01-produto/regras-de-negocio.md) |
| Desenvolver | [Arquitetura](docs/02-arquitetura/visao-geral.md) · [API](docs/02-arquitetura/api.md) · [Modelo de dados](docs/02-arquitetura/modelo-de-dados.md) · [Decisões](docs/02-arquitetura/decisoes/) |
| Desenhar | [Telas](docs/03-design/telas.md) · [Protótipo](docs/03-design/prototipo.md) |
| Acompanhar | [Roadmap](ROADMAP.md) · [Backlog](docs/04-projeto/backlog.md) |
| Contribuir | [CONTRIBUTING](CONTRIBUTING.md) |

Índice completo em [docs](docs/README.md).

---

Projeto Integrador · ADS1253 Programação Orientada a Objeto com Banco de Dados · PUC Goiás · 2026/2 · Prof. Welington Júlio.
