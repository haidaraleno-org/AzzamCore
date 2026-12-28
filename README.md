<div align="center">

# AzzamCore

**The custom economy, progression, and moderation core for AZZAM SERVER.**

[![Paper 26.3](https://img.shields.io/badge/Paper-26.3-DAA520?logo=minecraft&logoColor=white)](https://papermc.io/)
[![Java 25+](https://img.shields.io/badge/Java-25%2B-E76F00?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Build 13](https://img.shields.io/badge/Build-0.0.1--13-5865F2)](https://github.com/haidaraleno-org/AzzamCore)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

AzzamCore is a purpose-built Paper plugin. It brings the server's Rupiah and Gems economy, rank progression, vouchers, quests, achievements, player utilities, and staff tools into one integrated system.

[Features](#features) · [Compatibility](#compatibility) · [Install](#installation) · [Configuration](#configuration) · [Commands](#commands) · [Build](#building-from-source) · [License](#license--ownership)

</div>

---

## About

AzzamCore is developed specifically for **AZZAM SERVER**. It is not intended to be a drop-in economy plugin for arbitrary Bukkit servers. Its services are designed around the server's existing Vault economy, PlayerPoints Gems balance, LuckPerms rank hierarchy, and shop/progression plugins.

The plugin keeps its own persistent ledgers for systems such as bank balances, exchange transactions, vouchers, quests, achievements, vaults, and NPC placements. Third-party plugins provide integrations; AzzamCore owns the server-specific rules and player-facing flows.

## Features

| Area | Included systems |
|---|---|
| **Economy** | Rupiah cash routing, cash cap and bank overflow, player cash transfers, UTC-based Rupiah-to-Gems rates, transaction records, dynamic EconomyShopGUI pricing, daily and weekly rewards. |
| **Gems** | Gems balance and exchange menus, premium rank shop, additional Gems Store categories, purchase records, and voucher products. |
| **Ranks & moderation** | Rank catalogue, LuckPerms permission audit, rank upgrades, temporary MUTED overlays, warning history, freeze, kick, temporary/permanent bans, and staff access controls. |
| **Progression** | NPC quests, achievements, daily/weekly claims, premium kits, Jobs level perks, and persistent player vaults. |
| **World & PvP** | Spawn and random teleport, restricted premium flight area, passive mode, combat tagging, combat-log handling, and timed Danger Zones. |
| **Vouchers** | One-use redeem codes and physical vouchers for Rupiah, Gems, ranks, configured crate keys, and configured item rewards. Includes expiry, claim tracking, and offline physical-voucher delivery. |
| **Administration** | Read-only rank/plugin permission audit, economy and shop-rate controls, transaction and voucher management, NPC placement, and diagnostic logging. |

Features that integrate with another plugin are available only when that integration is installed and enabled. See [Plugin dependencies](#plugin-dependencies).

## Compatibility

> [!IMPORTANT]
> **AzzamCore Build 13 targets Paper 26.3 only.** It is compiled against Paper API `26.3.build.277-stable` and declares `api-version: '26.3'` in its plugin descriptor. Do not install this JAR on Spigot, Bukkit, Folia, or a different Paper release and assume it is supported. Other server implementations or API versions require a separate compatibility check.

| Component | Requirement |
|---|---|
| Minecraft server software | **Paper 26.3** |
| Server Java runtime | **Java 25 or newer**; Paper 26.1+ requires Java 25. |
| Build JDK | JDK 25 or newer. JDK 27 is the project's requested CI toolchain. |
| Apache Maven | Maven 3.9+ for the repository build script; Maven 3.10.3 is the intended CI version. |
| Plugin version | `0.0.1-13` |

The POM uses `maven.compiler.release=25`. This means CI can compile with JDK 27 while retaining Java 25 bytecode compatibility; it does **not** mean the plugin requires Java 27 to run. Paper's current requirements are documented in the [Paper getting-started guide](https://docs.papermc.io/paper/getting-started/).

## Plugin dependencies

### Required to start AzzamCore

These plugins are declared under `depend` in `plugin.yml`:

- **[VaultUnlocked 2.21.1](https://modrinth.com/plugin/vaultunlocked/version/2.21.1)** — the Vault-compatible drop-in fork used by this server. This release lists Paper 26.3 compatibility. Install VaultUnlocked instead of the outdated original Vault plugin; do not run both implementations together.
- **[PlayerPoints](https://www.spigotmc.org/resources/playerpoints.80745/)** — Gems balances and transactions.

A Vault-compatible **Economy provider** must also be registered with Bukkit's Services Manager. VaultUnlocked provides the bridge/API; it does not create a player economy by itself. EssentialsX Economy is one possible provider, but another compatible provider can be used. AzzamCore will disable itself during startup if the Vault Economy service or PlayerPoints API is unavailable.

### Optional integrations

These are declared as soft dependencies or optional integrations. Install only the ones used by your server:

| Plugin | Used for |
|---|---|
| **LuckPerms** | Rank audit, rank purchases/upgrades, temporary rank/mute management, and permission-based staff hierarchy. |
| **EssentialsX** (`Essentials`) / EssentialsUnlocked | Existing Essentials commands, kits, and a possible Vault economy provider. |
| **LPC** | Chat-side mute enforcement using the `lpc.muted` permission. |
| **TAB** + **PlaceholderAPI** | Custom cash/bank placeholders in TAB. PlaceholderAPI is optional; the custom expansion is registered only when it is enabled. |
| **ProtocolLib** | Optional per-viewer NPC head/look presentation. NPC dialogue uses ordinary inventory GUIs and does not require ProtocolLib. |
| **CoreProtect** | Optional server integration/load-order compatibility. |
| **Jobs Reborn** (`Jobs`) | Optional level-up utility perk integration. Jobs remains the profession/XP system. |
| **EconomyShopGUI** / EconomyShopGUI-Premium | Dynamic shop price updates and the existing shop configuration integration. |
| **AuctionHouse** | Rank-based listing entitlements when used by the server. |
| **QuickShop-Hikari** | Rank-based shop limits when used by the server. |
| **CrazyCrates** | Required only for crate-key purchases and Crate Key Voucher redemption. The Build 13 crate IDs are validated against AzzamCore's server-side allowlist. |

AzzamCore's `plugin.yml` also declares `loadbefore` for Jobs, EconomyShopGUI, EconomyShopGUI-Premium, AuctionHouse, and QuickShop-Hikari so its Vault routing can be registered before those economy consumers initialize.

## Installation

1. **Use a Paper 26.3 server** running Java 25 or newer. Other server implementations are not supported by this build.
2. Install and enable **VaultUnlocked 2.21.1**, **PlayerPoints**, and a Vault-compatible Economy provider. Do not install the original Vault alongside VaultUnlocked. Add any optional integrations required by your server, such as LuckPerms, EssentialsX, TAB, PlaceholderAPI, Jobs Reborn, or CrazyCrates.
3. Download the AzzamCore JAR from the repository's [Releases](https://github.com/haidaraleno-org/AzzamCore/releases) page or build it from source.
4. Put `AzzamCore-0.0.1-13.jar` in the server's `plugins/` directory.
5. Start or fully restart Paper. Check the console for the `AzzamCore enabled` message and resolve any missing-provider errors before allowing players to use the economy.
6. Review the generated files in `plugins/AzzamCore/` and configure them for your server before opening the relevant features to players.

Do not use `/reload` as a substitute for a full server restart when replacing the plugin JAR or changing plugin dependencies.

## Configuration

On first start, AzzamCore creates its data directory at `plugins/AzzamCore/`. The main defaults live in the JAR resources and are copied when the corresponding file does not already exist.

| File | Purpose |
|---|---|
| `config.yml` | Exchange limits, voucher allowlists, economy/bank rules, messages, moderation limits, shop-rate ranges, rewards, travel/spawn, combat, tips, and Jobs perk settings. |
| `rank-definitions.yml` | Rank catalogue used for display and read-only permission validation. It is not a replacement for the live LuckPerms database. |
| `gems-shop.yml` | Editable product/category catalogue for the additive Gems Store. |
| `state.yml` | Persisted UTC exchange-rate state. |
| `bank.yml` | Persistent bank ledger. |
| `transactions.yml` / `exchange-cooldowns.yml` | Exchange transaction records and cooldown state. |
| `shop-buy-rate.yml` / `shop-base-prices.yml` | Daily shop-rate state and original price snapshots used to avoid compounding. |
| `vouchers.yml` / `pending-voucher-deliveries.yml` | Voucher records and offline physical-voucher delivery queue. |
| `gems-store-purchases.yml` | Gems Store purchase journal. |
| `quests.yml` / `npc.yml` | Quest progress and configured NPC locations. |
| `achievements.yml` / `achievement-progress.yml` | Achievement claims and progress. |
| `vaults.yml` / `job-perks.yml` / `combat.yml` / `travel.yml` | Personal vaults, Jobs perk state, combat state, and travel-related state. |

### Important configuration notes

- **Existing files are respected.** The rank catalogue is copied only when `rank-definitions.yml` does not exist. The Gems Store catalogue is likewise created only when absent. Existing owner-edited files are not automatically replaced with JAR defaults.
- **LuckPerms groups remain your permission source of truth.** `rank-definitions.yml` describes the expected catalogue and permissions for auditing; it does not automatically migrate or rewrite your live groups. Review the rank migration instructions supplied with the full server distribution.
- **Gems Store products are catalogue-driven.** Prices, product names, icons, and supported reward references are configured in `gems-shop.yml`. Crate keys and reward vouchers must reference IDs allowed in `config.yml`.
- **Do not remove persistent ledgers during an upgrade.** In particular, keep `bank.yml`, `state.yml`, `transactions.yml`, `vouchers.yml`, `pending-voucher-deliveries.yml`, `gems-store-purchases.yml`, and player progression files. They contain live server state, not disposable defaults.
- **WorldGuard/FAWE policy is configured separately.** Follow the Build 13 installation notes and merge the provided FAWE fragment into the existing FAWE config. AzzamCore does not replace your complete generated FAWE configuration.

### Important default values

The shipped `config.yml` includes these starting values. Your existing live config may contain different owner-approved values:

| Setting | Shipped default |
|---|---:|
| Exchange range | Rp 640,000–Rp 1,920,000 per Gem |
| Maximum Gems per exchange | 1,000,000 |
| Cash cap | Rp 1,000,000 |
| Server-generated Vault income multiplier | 0.85 (85%) |
| Bank opening fee | Rp 2,000 |
| Quests required to open a bank account | 2 completed quests |
| UTC daily shop buy rate | 93–95% of base buy prices |
| Jobs perk milestones | Levels 10, 25, 50, and 100 |

Treat these as the defaults in the repository, not a statement about values already configured on a live server.

## Commands

AzzamCore registers its player/staff commands through Paper's command API. The main player-facing commands are:

| Command | Description |
|---|---|
| `/gems` | Open the Gems overview. |
| `/gems balance` | View your Gems balance. |
| `/gems exchange` | Open the Rupiah-to-Gems exchange menu. |
| `/gems ranks` / `/rankshop` | Open the premium rank shop. |
| `/gems shop` | Open the additional Gems Store. |
| `/exchangegems [amount]` | Open the exchange menu or exchange a specified whole-number amount of Gems. |
| `/redeem <code>` | Redeem a one-use voucher code. |
| `/daily` / `/weekly` | Claim the current UTC daily or ISO-weekly reward. |
| `/bank` | Open the bank menu. |
| `/paycash <player> <amount>` | Transfer spendable cash within the configured limits. |
| `/dropcash` | Create a redeemable cash note from spendable cash. |
| `/vault` | Open your rank-scaled personal vault when permitted. |
| `/quests` / `/achievements` | Open the quest journal or achievement catalogue. |
| `/spawn` / `/rtp` | Travel to configured spawn or a safe random location. |
| `/passive` / `/fly` | Toggle passive mode or permitted spawn-area flight. |
| `/playtime` / `/seen <player>` | View playtime or last-seen information. |

Staff moderation commands include `/warn`, `/warnings`, `/clearwarnings`, `/unwarn`, `/freeze`, `/unfreeze`, `/clearchat`, `/mute`, `/unmute`, `/kick`, `/tempban`, `/ban`, `/ban-ip`, `/unban`, and `/unban-ip`. Each has its own permission requirement; see `src/main/resources/plugin.yml` and the rank catalogue.

The `/azzamcore` command root is restricted to the console, server operators, and the configured DEV access policy. It contains administrative subcommands for rates, shop rates, vouchers, transactions, ranks, NPCs, bank administration, diagnostics, and permission audits. Use `/azzamcore help` in-game or from console for the current clickable help panel.

## Building from source

### Requirements

- Git
- JDK 25 or newer (JDK 27 is the requested CI build JDK)
- Apache Maven 3.9 or newer (Maven 3.10.3 is recommended for matching CI)
- Internet access to resolve Paper, LuckPerms, PlaceholderAPI, and Maven build dependencies

### Clone and build

```bash
git clone https://github.com/haidaraleno-org/AzzamCore.git
cd AzzamCore
mvn --version
mvn -U clean package
```

The POM pins the Paper API to `26.3.build.277-stable` and compiles with Java release 25. The resulting plugin JAR is:

```text
target/AzzamCore-0.0.1-13.jar
```

On Windows PowerShell, the same Maven command works from the repository root:

```powershell
mvn -U clean package
```

**Full-distribution note:** `scripts/build.ps1` is the extended Build 13 validation script. It expects the sibling `replacement-files/` tree from the full AZZAM SERVER distribution (including the EconomyShopGUI shop files and other integration overlays). This source-only GitHub repository does not contain that sibling directory, so use the Maven command above for a standalone repository checkout. Run the extended script from the complete Build 13 distribution when those overlays are available.

## GitHub Actions & Packages

The prepared CI toolchain is **Temurin JDK 27 + Apache Maven 3.10.3**. Its workflow compiles and packages AzzamCore, runs the source-only regression suite, verifies the generated JAR, and publishes the Maven package to the organization's GitHub Packages registry only after a successful push to `main`. Pull requests and non-main branches build and test without publishing.

The repository's POM currently defines these Maven coordinates:

```text
Group:    id.haidaraleno
Artifact: azzam-core
Version:  0.0.1-13
```

GitHub Packages publishing requires the `distributionManagement` entry supplied in the companion POM and a workflow with `contents: read` and `packages: write` permissions. The workflow uses the repository-scoped `GITHUB_TOKEN`; no personal access token needs to be stored. See GitHub's [Apache Maven registry guide](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry) and [Java/Maven publishing workflow guide](https://docs.github.com/en/actions/tutorials/publish-packages/publish-java-packages-with-maven).

**Activation:** the companion setup bundle includes the workflow, Maven publishing configuration, and source-only test runner. Add those files to the repository root and push them to GitHub; GitHub Actions will then run automatically on pushes and pull requests, with publishing restricted to successful `main`-branch runs.

## Troubleshooting

| Symptom | What to check |
|---|---|
| AzzamCore disables itself on startup | Confirm that VaultUnlocked and PlayerPoints are enabled and that a Vault-compatible Economy provider is registered. Read the first AzzamCore startup exception in the console. |
| Rank shop or rank moderation is unavailable | Confirm LuckPerms is installed, enabled, and that the expected groups/permissions exist. |
| Cash/bank values do not appear in TAB | Install and enable PlaceholderAPI and TAB, then verify the relevant expansion/placeholders are available. |
| Gems Store crate-key products are unavailable | Install CrazyCrates and verify the crate ID matches one of `vouchers.crate-keys` in AzzamCore's `config.yml`. |
| Shop prices are not updating | Confirm EconomyShopGUI is installed, the AzzamCore shop-rate service started, and the configured shop files are writable. |
| The rank audit reports unexpected permissions | Review direct and inherited LuckPerms grants and the actual loaded plugin permission registry. Do not blindly remove broad wildcards; apply only the specific remediation the audit recommends. |

When reporting an issue, include the AzzamCore version, exact Paper build, Java version, relevant startup log, and the affected feature. Remove player identifiers, voucher codes, IP addresses, and other private data from logs before sharing them.

## Contributing

Issues and pull requests are welcome for reproducible bugs, compatibility reports, and improvements that fit the AZZAM SERVER design. Please include reproduction steps and the exact Paper/Java/plugin versions involved. Avoid submitting live player data, private voucher codes, or production database files.

## License & ownership

This project is licensed under the **MIT License**. See the [`LICENSE`](LICENSE) file for the full license text.

Copyright (c) 2026 Haidar Aleno.

---

<div align="center">

**Built for AZZAM SERVER · Paper 26.3 · Build 13**

</div>
