# Teodor

Painel desktop para a rotina diária de desenvolvimento: tarefas e horas do Jira, pull requests, builds, agenda do Google e notificações na bandeja do Windows.

> O app se chama **Teodor**. O pacote Java (`com.devhub`) e a pasta de dados (`%USERPROFILE%\.devhub`) mantêm o nome antigo de propósito: renomear a pasta faria o app perder as configurações salvas.

## Recursos

- **Jira Cloud**: suas tarefas, horas lançadas hoje contra a meta, lançamento de horas (inclusive em tarefa de outra pessoa), criar e assumir tarefas, e cronômetro por tarefa (Play, Pausa e Parar) que lança o tempo no Jira com descrição.
- **Pull requests**: GitHub ou Bitbucket Cloud. Mostra status de revisão, CI e último commit, e avisa quando o estado muda. No Bitbucket, mostra se um pedido de alteração ainda está pendente ou já foi respondido.
- **Builds**: GitHub Actions ou TeamCity, com o resultado da última execução.
- **Google Calendar**: compromissos do dia e destaque do próximo evento.
- **Bandeja do Windows**: ícone com menu de ações rápidas. Fechar a janela mantém o monitoramento ativo.
- **Temas**: seis temas predefinidos, o tema **Dracula** e o tema **Personalizado**, gerado a partir de uma cor (Material 3).
- **Manual**: botão **Ajuda** no cabeçalho, com o manual completo do usuário.

## Pré-requisitos

- Windows 10 ou 11
- **JDK 21** (Zulu, Temurin ou outro). Não precisa de JavaFX instalado à parte: o Maven baixa.
- **Maven 3.9+**

Em algumas máquinas o JDK 21 falha ao abrir conexões locais. Se isso acontecer, crie a pasta `C:\dhtmp` e defina a variável antes de rodar:

```powershell
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=C:/dhtmp"
```

## Rodar a partir do código

```powershell
cd caminho\para\devhub
mvn javafx:run
```

Na primeira execução, abra **Configurações**, preencha as integrações que quiser usar e clique em **Salvar**. Os botões **Testar conexão** confirmam as credenciais antes de salvar.

## Gerar o pacote para Windows

O pacote é uma pasta com o `Teodor.exe` e um Java embutido. Quem recebe não precisa instalar o JDK.

```powershell
# 1. Compilar o JAR do projeto
$env:JAVA_HOME = "C:\caminho\para\jdk-21"
mvn -B -q clean package -DskipTests

# 2. Copiar as dependências de runtime
mvn -B -q dependency:copy-dependencies "-DoutputDirectory=target/app-lib" "-DincludeScope=runtime"

# 3. Manter só as bibliotecas JavaFX de Windows e incluir o JAR do projeto
Get-ChildItem target/app-lib -Filter 'javafx-*-21.0.12.jar' | Remove-Item -Force
Copy-Item target/devhub-1.0.0.jar target/app-lib/ -Force

# 4. Criar a pasta do aplicativo com o jpackage
if (-not (Test-Path C:\dhtmp)) { New-Item -ItemType Directory C:\dhtmp | Out-Null }
& "$env:JAVA_HOME\bin\jpackage.exe" --type app-image --name Teodor --app-version 1.0.0 `
  --vendor "Seu Nome ou Empresa" --input target/app-lib --main-jar devhub-1.0.0.jar `
  --main-class com.devhub.Launcher --dest target/dist `
  --icon src/main/resources/img/teodor.ico `
  --java-options "-Djdk.net.unixdomain.tmpdir=C:/dhtmp"
```

O resultado fica em `target\dist\Teodor\` (executável: `Teodor.exe`). A pasta `target` não vai para o GitHub.

## Instalar na sua máquina

1. Copie a pasta gerada para uma pasta do seu usuário, fora de `AppData`:

```powershell
Copy-Item target\dist\Teodor "$env:USERPROFILE\Teodor" -Recurse -Force
```

2. Crie um atalho na área de trabalho:

```powershell
$desktop = [Environment]::GetFolderPath('Desktop')
$s = (New-Object -ComObject WScript.Shell).CreateShortcut("$desktop\Teodor.lnk")
$s.TargetPath = "$env:USERPROFILE\Teodor\Teodor.exe"
$s.WorkingDirectory = "$env:USERPROFILE\Teodor"
$s.IconLocation = "$env:USERPROFILE\Teodor\Teodor.exe,0"
$s.Save()
```

**Atualizar:** gere o pacote de novo e repita o passo 1. As configurações ficam em `%USERPROFILE%\.devhub`, fora da pasta do programa, então não se perdem.

**Desinstalar:** apague a pasta `%USERPROFILE%\Teodor` e o atalho da área de trabalho.

O app não é assinado digitalmente, então o Windows pode mostrar o aviso do SmartScreen na primeira execução. Escolha **Mais informações** e depois **Executar assim mesmo**.

## Temas

Em **Configurações › Aparência** você escolhe:

| Tema | Descrição |
|---|---|
| Escuro (padrão) | Fundo grafite, destaque azul |
| Claro | Fundo claro, textos escuros |
| Oceano | Azul-marinho, destaque ciano |
| Floresta | Verde-escuro, destaque verde |
| Ametista | Roxo-escuro, destaque violeta |
| Âmbar | Tons quentes escuros, destaque âmbar |
| Dracula | Paleta do Dracula (`darcula/notepad-plus-plus`) |
| Personalizado | Gerado a partir de uma cor-semente, no modo claro ou escuro |

Cada tema é um arquivo `src/main/resources/css/themes/theme-<id>.css` com as variáveis `-dh-*`. Para criar um tema novo, copie um arquivo existente, troque as cores e adicione o tema à lista `ThemeManager.THEMES`.

O tema personalizado usa o cálculo de cores da Material Color Utilities (Google, Apache 2.0). O CSS gerado fica em `%USERPROFILE%\.devhub\themes\`.

## Credenciais

Os tokens ficam só em Configurações. Nunca os coloque no código, no README nem em commits.

### Jira Cloud (API token com escopos)

1. Acesse https://id.atlassian.com/manage-profile/security/api-tokens e crie um token com escopos.
2. Marque os escopos `read:jira-work`, `write:jira-work` e `read:jira-user`.
3. Em Configurações › Jira Cloud: **Domínio** (`sua-empresa.atlassian.net`), **E-mail** e **API token**.

Os escopos de escrita são necessários para lançar horas, criar tarefas e atribuí-las.

### Bitbucket Cloud (API token com escopos)

Crie um API token em https://id.atlassian.com/manage-profile/security/api-tokens com estes escopos de leitura:

- `read:user:bitbucket`
- `read:pullrequest:bitbucket`
- `read:repository:bitbucket`

O escopo de pull request não inclui o de repositório, então os três são necessários. Em Configurações › Pull requests, escolha **Bitbucket**, e em **Repositórios** informe o workspace (ex.: `minha-equipe`) para trazer os PRs de todos os repositórios dele, ou `workspace/repo` para um repositório específico.

### GitHub (Personal Access Token)

1. Acesse https://github.com/settings/tokens. Use um token **fine-grained** com leitura de **Pull requests**, **Contents**, **Checks** e **Metadata**, ou um token classic com o escopo `repo`.
2. Em Configurações › Pull requests: **Provedor** = GitHub, **Usuário**, **Token** e **Repositórios** no formato `org/app1, org/app2`.

### Servidor de build

- **GitHub Actions**: o mesmo token do GitHub, com leitura de **Actions** e **Contents**. Em **Projetos**, uma linha por aplicativo: `Nome;owner/repo;arquivo-do-workflow.yml`.
- **TeamCity**: access token em *My Settings & Tools → Access Tokens* do servidor. Em **Projetos**: `Nome;buildTypeId` (ou `Nome;buildTypeId;publicacaoBuildTypeId`). O botão **Importar todas do TeamCity** preenche a lista automaticamente.

### Google Calendar (OAuth 2.0)

1. No [Google Cloud Console](https://console.cloud.google.com), crie um projeto e ative a **Google Calendar API**.
2. Em **Tela de consentimento OAuth**, adicione o seu e-mail em **Usuários de teste** (se o tipo for *Externo*).
3. Em **Credenciais**, crie um **ID do cliente OAuth** do tipo **Aplicativo para computador** e baixe o JSON.
4. Salve o arquivo como `%USERPROFILE%\.devhub\credentials.json` (ou informe outro caminho em Configurações › Google Calendar).
5. Clique em **Autenticar Google**. O navegador abre para autorizar o acesso. O token é salvo em `%USERPROFILE%\.devhub\google-tokens\`.

## Dados locais

Tudo fica em `%USERPROFILE%\.devhub\`:

| Arquivo | Conteúdo |
|---|---|
| `config.json` | Configurações e tokens |
| `config.json.bak` | Cópia da versão anterior, feita a cada Salvar |
| `config.json.corrupt-…` | Cópia preservada se o arquivo não puder ser lido |
| `credentials.json` | Cliente OAuth do Google |
| `google-tokens\` | Autorização da agenda |
| `themes\` | CSS do tema personalizado |
| `ajuda\ajuda.html` | Cópia do manual, regravada ao abrir a Ajuda |

Os tokens são gravados em texto puro. Proteja a pasta do seu usuário.

## Estrutura do código

```
src/main/java/com/devhub/
├── Launcher.java             # main() sem estender Application (evita erro de módulos JavaFX)
├── MainApp.java              # Stage, splash, bandeja e ligação entre monitor e UI
├── color/                    # Material Color Utilities (cópia do código oficial, Apache 2.0)
│   └── SeedScheme.java       # Gera os papéis de cor a partir de uma cor-semente
├── config/                   # AppConfig (campos) e ConfigStore (config.json)
├── model/                    # Records de domínio e TimeFormat (1h 30m ↔ segundos)
├── service/
│   ├── RestClient            # HttpClient nativo + Jackson
│   ├── JiraService           # Jira Cloud REST API v3
│   ├── BitbucketService      # Bitbucket Cloud REST 2.0
│   ├── GitHubService         # PRs, revisões e CI do GitHub
│   ├── BuildService          # Builds do GitHub Actions
│   ├── TeamCityService       # Builds do TeamCity (REST 2023.11)
│   ├── GoogleCalendarService # Calendar API v3 + OAuth 2.0
│   ├── MonitorService        # Consultas periódicas e detecção de mudanças
│   ├── ParallelMap           # Buscas de build em paralelo (até 8 ao mesmo tempo)
│   └── ReplyTracker          # Conversas de PR: pedido pendente ou respondido
├── notification/             # Bandeja e notificações do sistema
└── ui/                       # Controllers, diálogos, ThemeManager e TaskTimer (cronômetro)
src/main/resources/
├── fxml/                     # main.fxml, settings.fxml, splash.fxml
├── css/                      # theme-base.css e css/themes/theme-*.css
├── help/ajuda.html           # Manual do usuário
└── img/                      # Ícone, marca e arte da tela de abertura
```

## Observações

- **Atualização**: o monitor roda a cada N minutos (Configurações › Rotina). O botão **Atualizar** força uma consulta imediata. Cada ciclo normalmente leva menos de um minuto, e a janela principal só abre depois da primeira carga (limite de três minutos).
- **Cronômetro**: o tempo fica na memória. Se o Teodor fechar com um cronômetro rodando, o tempo se perde.
- **Primeira detecção**: um PR ou build visto pela primeira vez só é registrado. Notificações começam nas mudanças seguintes.
- **Limites**: as consultas leem a primeira página de resultados (até 100 itens). As conversas de PR são lidas só nos PRs com alteração pedida, e apenas no Bitbucket.

## Créditos

- **Criador:** Sadraque Braz Caetano Silva.
- **Desenvolvimento com auxílio de IA:** o código e a documentação foram escritos com apoio do Claude (Anthropic), sob a direção e a revisão do criador.
- **Bibliotecas:** JavaFX, Jackson, Google API Client for Java e Material Color Utilities (Apache License 2.0).
