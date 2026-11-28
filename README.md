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
- [IDEs compatíveis](#ides-compatíveis)
- [Build e testes](#build-e-testes)
- [Segurança por padrão](#segurança-por-padrão)
- [Autor](#autor)

---

## Visão geral

O **CreatingJ Code para JetBrains** conecta-se exclusivamente ao `creatingj-backend` (`/api/v1`), trazendo chat de IA com streaming SSE, contexto seletivo do editor, diffs nativos com `DiffManager` + `Ctrl+Z`, Agent Runs e aprovações de tarefas remotas diretamente para a barra lateral da IDE.

---

## IDEs compatíveis

Construído sobre `com.intellij.modules.platform` (build `243+`), o mesmo pacote `.zip` funciona em toda a família JetBrains (`2024.3+` / `2025.x`):

- IntelliJ IDEA (Community & Ultimate)
- WebStorm · PyCharm · Android Studio · RustRover · Rider · GoLand · PhpStorm · CLion · RubyMine

---

## Build e testes

```bash
./gradlew test
./gradlew buildPlugin
```

O pacote instalável é gerado em `build/distributions/creatingj-jetbrains-0.1.0.zip` (`Settings → Plugins → Install Plugin from Disk...`).

---

## Segurança por padrão

- **Zero chave de provedor no plugin:** nenhuma API key de IA é configurada na IDE ou embutida no `.zip`.
- **Cofre nativo `PasswordSafe`:** tokens de sessão ficam exclusivamente no cofre criptografado da JetBrains/SO.
- **Projeto confiável obrigatório:** leitura de arquivos, patches e comandos exigem projeto confiável e bloqueiam `.env`, chaves privadas e comandos destrutivos.

---

## Autor

Criado por **João Vitor Prestes Grando** ([@jvpgjava](https://github.com/jvpgjava)).
