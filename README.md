> **Branch `main-test` (ShellGPT-Test):** branch untuk menguji fitur di luar Termux.
> Kode Termux, bootstrap, dan workflow-nya dihapus di branch ini. Aplikasinya bernama
> **ShellGPT-Test** dengan package `com.suirei.shellgpt.test`, sehingga bisa terpasang
> berdampingan dengan ShellGPT (login dan riwayat chat terpisah). targetSdk 35.

<div align="center">

# ShellGPT

### Your AI. Your Device. Your Local Compute.

**A chat-first AI assistant designed to execute computing tasks locally on Android through an internal Termux environment.**

![Platform](https://img.shields.io/badge/platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Execution](https://img.shields.io/badge/execution-local-2563EB?style=for-the-badge)
![Interface](https://img.shields.io/badge/interface-chat--first-8B5CF6?style=for-the-badge)

</div>

---

## The vision

ShellGPT brings AI-assisted computing onto the user's own Android device.

The concept is similar to ChatGPT executing Python in a server-side computing environment. The defining difference is **where the work happens**:

| Server-based AI execution | ShellGPT |
|---|---|
| Code runs in a server environment | Commands and programs run locally on Android |
| AI controls a remote execution environment | AI controls the device's internal Termux runtime |
| Results return from the server | Results return from the user's device |

> **ShellGPT is not simply a terminal with an AI assistant. It is an AI assistant with a local computing environment.**

The user communicates through chat. The AI handles the technical work.

## How it works

```mermaid
flowchart TD
    U([User]) -->|Natural-language request| AI[ChatGPT / AI Controller]
    AI -->|Tool calls and execution plan| EC[ShellGPT Execution Controller]
    EC -->|Local operations| T[Internal Termux Runtime]
    T -->|stdout, stderr, exit status, output| R[Execution Results]
    R -->|Feedback| AI
    AI -->|Next tool call when needed| EC
    AI -->|Final response| U
```

### The execution cycle

1. **Understand** — ChatGPT interprets the user's request and determines the desired outcome.
2. **Plan** — the AI selects the tools and steps needed to complete the task.
3. **Execute** — the Execution Controller translates AI tool calls into local operations.
4. **Observe** — Termux runs the commands and returns actual execution results.
5. **Evaluate** — the AI analyzes the output, checks whether the task succeeded, and determines what to do next.
6. **Continue** — when more work is needed, the AI initiates the next execution step. Otherwise, it reports the result to the user.

The terminal is an execution layer behind the chat interface—not the primary interface the user is expected to operate.

## Core architecture

| Component | Responsibility |
|---|---|
| **ChatGPT / AI Controller** | Understands requests, plans work, chooses tools, evaluates results, and decides next steps |
| **ShellGPT Execution Controller** | Converts AI tool calls into operations that the local runtime can execute |
| **Internal Termux Runtime** | Executes shell commands, scripts, programs, and local computing tasks |
| **Result Feedback** | Returns process output and status to the AI for analysis and follow-up |

## Local computing capabilities

The intended environment is designed to support local computing capabilities available through Termux, subject to device architecture, installed packages, Android permissions, and runtime configuration.

| Area | Intended capabilities |
|---|---|
| Shell | Bash and compatible command-line tools |
| Python | Python runtime and package ecosystem through `pip` |
| Package management | `pkg`, `apt`, and `dpkg` |
| Development | Git, compilers, and available toolchains |
| Linux utilities | Compatible command-line utilities and programs |
| Local files | File and directory operations within available access |
| Automation | Multi-step tasks that can be performed in the local environment |

**Capability status matters:** a binary being present in a bootstrap does not prove that every function is installed, executable, or validated on a physical device. Availability, installation, execution, and device-level validation are distinct states.

## AI authority and user intent

ShellGPT is intended to let the AI perform real actions on the local device—not merely explain how the user could perform them manually.

The user's explicitly stated design intent and expectations are:

- Sensitive actions explicitly requested by the user are intended to be carried out.
- Risky actions explicitly requested by the user are intended to be carried out.
- The AI is intended to have direct, automatic access to the device through ShellGPT's local execution capabilities, so the user does not have to manually type terminal commands for ordinary workflows.
- Instructions originating from the user are intended to be acted upon, rather than silently reduced to suggestions or replaced with unrelated actions.
- The user has expressly stated that this intent is conscious and that they understand the possible consequences.

This is a core product-intent statement: a request should not be rejected solely because it is categorized as sensitive or risky. The AI should understand the user's actual instruction and intent, and carry out the requested work whenever it is technically possible and permitted.

### Intent, capability, and actual execution

The implementation must distinguish three things:

| Dimension | Meaning |
|---|---|
| **User authorization and intent** | What the user has consciously requested and authorized |
| **Technical capability** | What the application and runtime can actually perform on the device |
| **External constraints** | Android permissions, application sandbox, file access, root status, package availability, and applicable safety or legal requirements |

Direct AI access means the AI can initiate local operations through ShellGPT's execution interface. It does not, by itself, grant Android root privileges, bypass the application sandbox, or remove operating-system restrictions. The AI must report actual outcomes truthfully: it must not claim that an action succeeded if it failed or could not be performed with the available access.

## Design principles

- **Chat-first experience:** the user communicates with the AI; the terminal is not the main user interface.
- **Local execution:** commands and programs run on the Android device, not in the AI server environment.
- **AI-directed workflow:** the AI plans, executes, inspects results, corrects errors, and continues.
- **Direct local operation:** the AI can initiate device-local tasks through the Execution Controller without requiring the user to operate the terminal manually.
- **Real feedback loop:** actual output and process status return to the AI and inform its next action.
- **Practical local computing:** the runtime aims to expose the computing capabilities supported by the device and installed environment.
- **Honest execution reporting:** feature presence must not be confused with successful testing; limitations and failures must be reported accurately.

## The end goal

ShellGPT aims to make local computing feel like working with an AI assistant:

You describe what needs to be done. The AI determines how to do it, operates the local computing environment, inspects the results, and continues working toward the requested outcome.

<div align="center">

### The user talks to the AI. The AI works on the device.

**Not a terminal that happens to have AI.**  
**An AI that can use a local computing environment.**

</div>

---

## Current status

| Part | Status |
|---|---|
| Chat with ChatGPT (Sign in with ChatGPT, streaming, chat history, model picker) | Implemented, tested on device |
| Termux bootstrap for `com.suirei.shellgpt` | Built and verified ([release `bootstrap-20261206-1440`](https://github.com/RyouRey/ShellGPT-New/releases/tag/bootstrap-20261206-1440)); not yet tested on a device |
| ShellGPT apt repository (GitHub Pages, GPG-signed) | Base packages published to the `gh-pages` branch (190 packages) |
| Internal Termux runtime inside the app | Implemented: bootstrap installer and a manual Terminal screen (drawer → Terminal); not yet tested on a device |
| AI command execution (Execution Controller) | Not implemented yet |

The sections above describe the intended product. This table describes what exists today.

## Repository layout

| Path | Contents |
|---|---|
| [`app/`](app/) | Android app (Kotlin, Jetpack Compose) |
| [`bootstrap/`](bootstrap/README.md) | Scripts that build the Termux bootstrap and the ShellGPT apt repository |
| [`.github/workflows/bootstrap.yml`](.github/workflows/bootstrap.yml) | GitHub Actions workflow for the bootstrap and packages |
| [`ShellGPT-Design-and-Intentions.md`](ShellGPT-Design-and-Intentions.md) | Design notes and intentions |

## Building the app

1. Open the repository root in Code On The Go or Android Studio.
2. Sync Gradle.
3. Run `:app:assembleDebug`.

Requirements: Android 8.0+ (minSdk 26), ARM64 device, primary Android user. The Gradle wrapper script (`gradlew`) is not included; use the IDE's Gradle.

The first build downloads the Termux bootstrap (≈113 MB) from GitHub Releases and verifies its SHA-256, so it needs internet access; the APK grows by about the same size. To build offline, place `bootstrap-aarch64.zip` from the release in `bootstrap/bootstrap-aarch64.zip`. The app targets SDK 28 because Android 10+ only lets apps targeting SDK 28 or lower run programs from their own data directory, which the internal Termux needs (the same reason the Termux app does).

For the Termux bootstrap and package repository, see [`bootstrap/README.md`](bootstrap/README.md).
