# Changelog — CreatingJ Code (JetBrains)

Todas as mudanças relevantes deste plugin são documentadas neste arquivo.

## [0.1.0] - 2026-11-28

### Adicionado
- **F0 — Fundação & API v1:** projeto Kotlin + Gradle Wrapper (`8.14.2`) + IntelliJ Platform Gradle Plugin sobre `com.intellij.modules.platform` (build `243+`), cliente HTTP `/api/v1`, parser SSE UTF-8 com cancelamento, redação de segredos e configurações (`Settings > Tools > CreatingJ`).
- **F1 — Autenticação PKCE `S256`:** servidor loopback local (`127.0.0.1`), validação de `state` em tempo constante, armazenamento exclusivo no cofre `PasswordSafe`, refresh automático com rotação de tokens e ações `Entrar`/`Sair`.
- **F2 — ToolWindow de Chat IA:** painel nativo compatível com temas Light/Darcula, mascote 3D CreatingJ, parser Markdown seguro (`SafeMarkdownParser`, anti-XSS), cópia de blocos de código, histórico de conversas e cancelamento remoto (`/cancel`).
- **F3 — Contexto do Editor & Diagnósticos:** `ContextGuard` bloqueando `.env*`, chaves, certificados e traversal fora do workspace, verificação obrigatória de `Trusted Project`, coleta de diagnósticos via `DaemonCodeAnalyzerEx` e ações `Explicar Seleção` e `Corrigir Problemas do Arquivo`.
- **F4 — Diff Nativo & Patch Seguro:** `PatchPolicy` com proteção reforçada em arquivos de CI/build/scripts, detecção de conflito `SHA-256` anti-TOCTOU, revisão lado a lado via `DiffManager` e aplicação via `WriteCommandAction` com `Ctrl+Z`.
- **F5 — Agente & Política de Comandos:** `CommandPolicy` bloqueando encadeamento de shell, comandos destrutivos e exfiltração com hash de aprovação vinculado ao workspace, `AgentCoordinator` com auto-rejeição de propostas inseguras e ação `Executar Agente no Projeto`.
- **F6 — Tarefas Remotas:** aba **Tarefas Remotas** na ToolWindow com sincronização de tarefas, timeline de eventos e aprovações `APPROVE`/`REJECT` com pré-visualização de diff redigida.
- **F7 — Release & Auditoria de Segurança:** suíte de regressão de segurança de empacotamento e geração do pacote universal `creatingj-jetbrains-0.1.0.zip`.
