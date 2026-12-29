# Operação

Como publicar, copiar, restaurar e apagar.

A demonstração pública usa **só as telas, na Vercel**, com respostas gravadas da API (seção 0). As outras
seções valem para a API num servidor: foram ensaiadas localmente e nunca publicadas.

## 0. Demonstração na Vercel

No ar em <https://document-flow-three.vercel.app>. Para refazer do zero: na Vercel, importe o repositório e escolha `web` como *Root Directory*. O resto vem do `web/vercel.json`,
e não há variável nem segredo para configurar. Cada push na `main` publica de novo.

O site tem duas partes: a página de apresentação (`landing/site`) na raiz e as telas em `/app/`. O `npm run build:demo`
junta as duas em `web/dist`. A página está fora do *Root Directory*, então a opção da Vercel que inclui arquivos
de fora dele precisa ficar ligada (é o padrão).

A abertura mostra fotos das telas de verdade, com os dados gravados, em `landing/site/assets/telas`. Se uma dessas telas mudar,
refaça as fotos com Chrome e FFmpeg: dentro de `web/`, `npm i --no-save playwright-core && node ../landing/telas/capturar.mjs`.
O script mostra onde ficou cada valor; copie para `CELLS`, em `landing/site/open.js`, senão os papéis pousam fora do lugar.

A imagem do fechamento e as cenas do vídeo são feitas no Blender. Para refazer, com Blender 5, FFmpeg, Chrome e uma placa NVIDIA:
`bash landing/film/render.sh <pasta de trabalho>`. `preview.sh`, na mesma pasta, faz uma prova rápida.

As respostas ficam em `web/src/demo/recorded.json`. Para gravar outra vez, por exemplo depois de mudar uma
regra ou uma resposta da API, com a aplicação local no ar:

```bash
DEMO_OWNER_EMAIL=gravacao@exemplo.com.br bash samples/demo.sh
cd web
DEMO_EMAIL=gravacao@exemplo.com.br DEMO_PASSWORD=uma-senha-de-demonstracao node demo/record.mjs
npm test && npm run build:demo
```

O e-mail precisa ser novo a cada gravação, porque o script cadastra uma organização.

## 1. Publicar a API num servidor

Você precisa de um servidor Linux com Docker (4 GB de memória; o antivírus sozinho usa perto de 2 GB) e
de um domínio apontando para ele, com as portas 80 e 443 abertas.

```bash
git clone <repositório> documentflow && cd documentflow
cp deploy/env.prod.example .env    # preencha; o arquivo explica como gerar senhas e chaves
docker compose -f compose.prod.yaml up -d --build
```

- O Caddy pede o certificado HTTPS sozinho e é o único com porta aberta.
- Aponte o domínio só por IPv4 (registro A). Sem IPv6 ligado no Docker, quem chegasse por IPv6 apareceria
  com um IP interno único, e o limite de tentativas valeria para todos juntos.
- Na primeira subida o ClamAV baixa a base de assinaturas; a aplicação só sobe depois dele.
- O **cadastro vem fechado** e a documentação da API, desligada. O `deploy/env.prod.example` já a liga
  (`SWAGGER_ENABLED=true`), porque é por ela que o visitante experimenta.

Depois da primeira subida, carregue a demonstração:

```bash
scripts/reset-demo.sh --apagar-tudo
```

Ela cria a sua conta (`DEMO_OWNER_*`), envia os documentos inventados de `samples/` e cria a conta **só de
leitura** (`DEMO_VIEWER_*`). Enquanto carrega, o Caddy fica fora do ar e o cadastro aberto só atende de
dentro do servidor.

**O que o visitante faz:** abre o domínio, que leva ao `/swagger-ui.html`; chama `POST /auth/login` com a
conta de visitante; copia o `accessToken` para o botão *Authorize*; e consulta notas, documentos,
divergências e relatórios. Envio e alterações respondem 403. A senha dessa conta é a que você divulga (no
README ou na página), e por isso ela não é bloqueada por tentativas erradas; o limite por IP continua.

Para testar na própria máquina, use `SITE_ADDRESS=localhost`: o certificado é de uma autoridade própria
do Caddy, e o navegador vai avisar.

**Atualizar:** `git pull` e o mesmo `up -d --build`. Faça um backup antes; as migrações rodam na subida.

## 2. Backup e restauração

```bash
scripts/backup.sh                                    # grava em backups/<data e hora>/
scripts/restore.sh backups/<data e hora> --substituir
```

O backup tem o banco (`db.dump`), os arquivos enviados (`files.tar`) e as somas de conferência. A fila não
entra: o banco é a fonte da verdade.

Na demonstração, que se recria sozinha, o backup diário é dispensável e evita guardar o IP dos visitantes.

Meta (RNF-16): perder no máximo 24 h de dados e voltar em até 4 h. Para isso, um backup diário e uma cópia
**fora do servidor**:

```cron
0 3 * * *  cd /opt/documentflow && scripts/backup.sh && find backups -mindepth 1 -maxdepth 1 -mtime +30 -exec rm -rf {} +
```

A cópia para fora depende de onde você guardar e não está incluída. O backup contém os documentos e os
hashes de senha: proteja-o como o próprio banco.

Para os outros ambientes, escolha com `PROJECT` e `COMPOSE_FILE`:

```bash
PROJECT=documentflow COMPOSE_FILE=compose.yaml scripts/backup.sh
```

## 3. Retenção e LGPD

| Dado | Onde | Guarda |
|---|---|---|
| Documentos enviados e registros extraídos | Banco e volume de arquivos | Enquanto a organização existir |
| Nome, e-mail e hash de senha | Banco | Enquanto a conta pertencer a alguma organização |
| Auditoria (com IP) | Banco | Enquanto a organização existir |
| IP de quem entra, visitantes da demonstração inclusive | Auditoria e backups | Até a próxima limpeza; nos backups, mais 30 dias |
| Backups | `backups/` e a cópia externa | 30 dias |
| Logs da aplicação | Saída do contêiner | Sem CPF, chave de acesso ou conteúdo de documento |

- **Demonstração:** `scripts/reset-demo.sh --apagar-tudo` zera banco, arquivos e fila e recarrega as duas
  contas e os dados de exemplo. Uma vez por semana no cron basta:
  `0 4 * * 1  cd /opt/documentflow && scripts/reset-demo.sh --apagar-tudo`
- **Pedido de exclusão:** `scripts/delete-organization.sh <id> --apagar` apaga as linhas e os arquivos da
  organização, e as contas que só existiam nela. O que já está em backup sai quando o backup vencer. O id
  está na resposta do cadastro e do login.
- **Antes de dados reais**, ainda falta: confirmar com um contador o prazo de guarda fiscal (a referência
  usual são 5 anos) antes de automatizar qualquer expurgo; publicar aviso de privacidade; definir quem
  responde como encarregado; e cifrar os discos do servidor.

## 4. Se algo falhar

| Sintoma | Onde olhar |
|---|---|
| A aplicação não sobe | `docker compose -f compose.prod.yaml logs app` |
| Envio responde 503 | O ClamAV está fora: `... logs clamav` |
| Documentos parados em `QUEUED` | `... logs app` e a fila em `... exec rabbitmq rabbitmqctl list_queues` |
| Certificado não sai | O domínio aponta para o servidor? Portas 80 e 443 abertas? `... logs caddy` |
