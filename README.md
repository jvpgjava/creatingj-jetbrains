<p align="center">
  <img src=".github/assets/creatingj-mascot.png" alt="Mascote CreatingJ" width="220" />
</p>

<h1 align="center">CreatingJ Code — Plugin JetBrains</h1>

<p align="center">
  <strong>Não existe limite para sua imaginação.</strong>
</p>

<p align="center">
  Plugin oficial da plataforma <strong>CreatingJ</strong> para <strong>IntelliJ IDEA, WebStorm, PyCharm, Android Studio, RustRover, Rider, GoLand, PhpStorm, CLion e RubyMine</strong>.
</p>

---

## Sumário

- [Visão geral](#visão-geral)
- [Funcionalidades](#funcionalidades)
- [IDEs compatíveis](#ides-compatíveis)
- [Instalação local (.zip)](#instalação-local-zip)
- [Build e testes](#build-e-testes)
- [Segurança por padrão](#segurança-por-padrão)
- [Autor](#autor)

---

## Visão geral

O **CreatingJ Code para JetBrains** conecta-se exclusivamente ao `creatingj-backend` (`/api/v1`), trazendo chat de IA com streaming SSE, contexto seletivo do editor, diffs nativos com `DiffManager` + `Ctrl+Z`, Agent Runs e aprovações de tarefas remotas diretamente para a barra lateral da IDE.

---

## Funcionalidades

- **Autenticação PKCE `S256` + `PasswordSafe`:** login via navegador com callback loopback (`127.0.0.1`), validação de `state` em tempo constante e refresh automático com rotação de tokens.
- **ToolWindow CreatingJ (Light & Darcula):** chat com streaming SSE em tempo real, cancelamento local e remoto, histórico de conversas, parser Markdown seguro (anti-XSS) e botão de copiar blocos de código.
- **Ações de Contexto no Editor:** `Explicar Seleção` e `Corrigir Problemas do Arquivo` no menu de contexto do editor e em `Tools > CreatingJ`, com coleta de diagnósticos (`DaemonCodeAnalyzerEx`).
- **Diff Nativo & Undo:** revisão lado a lado no `DiffManager` da IDE, validação de conflito `SHA-256` anti-TOCTOU e aplicação via `WriteCommandAction` preservando `Ctrl+Z`.
- **Agente no Projeto:** `Tools > CreatingJ > Executar Agente no Projeto` com política local determinística bloqueando encadeamento de shell, comandos destrutivos e exfiltração.
- **Tarefas Remotas:** aba dedicada na ToolWindow para acompanhar timeline de eventos e aprovar ou recusar solicitações pendentes de runners remotos.

---

## IDEs compatíveis

Construído exclusivamente sobre `com.intellij.modules.platform` (build `243+`), um único pacote `.zip` funciona em toda a família JetBrains (`2024.3+` / `2025.x`):

- IntelliJ IDEA (Community & Ultimate)
- WebStorm · PyCharm · Android Studio · RustRover · Rider · GoLand · PhpStorm · CLion · RubyMine

---

## Instalação local (.zip)

1. Gere o pacote com `./gradlew buildPlugin` (ou `.\gradlew.bat buildPlugin` no Windows).
2. Na IDE JetBrains, abra **Settings / Preferences → Plugins → ícone de engrenagem → Install Plugin from Disk...**.
3. Selecione `build/distributions/creatingj-jetbrains-0.1.0.zip` e reinicie a IDE.
4. Configure a URL do servidor em **Settings → Tools → CreatingJ** (padrão local: `http://127.0.0.1:8080` / `http://localhost:4200`) e entre via **Tools → CreatingJ → Entrar na CreatingJ** ou pela ToolWindow lateral.

---

## Build e testes

Requer **JDK 21**:

```bash
./gradlew test
./gradlew buildPlugin
```

No Windows (PowerShell):

```powershell
.\gradlew.bat test
.\gradlew.bat buildPlugin
```

---

## Segurança por padrão

- **Zero chave de provedor no plugin:** nenhuma API key de IA (`STAC_API_KEY`, `CRJ_API_KEY`, etc.) existe nas configurações ou no pacote `.zip`.
- **Cofre nativo `PasswordSafe`:** tokens de sessão ficam exclusivamente no cofre criptografado da JetBrains/SO.
- **Projeto confiável obrigatório (`Trusted Project`):** leitura de arquivos, patches e agente exigem projeto confiável e bloqueiam `.env*`, chaves privadas, certificados, traversal e comandos perigosos.
- **Transporte seguro:** HTTP sem TLS é permitido apenas em loopback local (`localhost`, `127.0.0.1`, `::1`); servidores remotos exigem HTTPS.

---

## Autor

Criado por **João Vitor Prestes Grando** ([@jvpgjava](https://github.com/jvpgjava)).
