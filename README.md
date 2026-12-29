<div align="center">

# AzzamCore

**The custom economy, progression, and moderation core for AZZAM SERVER.**

[![Paper 26.3](https://img.shields.io/badge/Paper-26.3-DAA520?logo=minecraft&logoColor=white)](https://papermc.io/)
[![Java 25+](https://img.shields.io/badge/Java-25%2B-E76F00?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

AzzamCore is a purpose-built Paper plugin. It brings the server's Rupiah and Gems economy, rank progression, vouchers, quests, achievements, player utilities, and staff tools into one integrated system.

[Features](#features) · [Compatibility](#compatibility) · [Install](#installation) · [Configuration](#configuration) · [Taxes](#taxes) · [Commands](#commands) · [Build](#building-from-source) · [License](#license--ownership)

</div>

---

## About

AzzamCore is developed specifically for **AZZAM SERVER**. It is not intended to be a drop-in economy plugin for arbitrary Bukkit servers. Its services are designed around the server's existing Vault economy, PlayerPoints Gems balance, LuckPerms rank hierarchy, and shop/progression plugins.

The plugin keeps its own persistent ledgers for systems such as bank balances, exchange transactions, vouchers, quests, achievements, vaults, and NPC placements. Third-party plugins provide integrations; AzzamCore owns the server-specific rules and player-facing flows.

## Features

| Area | Included systems |
|---|---|
| **Economy** | Rupiah cash routing, cash cap and bank overflow, player cash transfers, UTC-based Rupiah-to-Gems rates, transaction records, dynamic EconomyShopGUI pricing, configurable purchase PPN and Vault-income withholding, daily and weekly rewards. |
| **Gems** | Gems balance and exchange menus, premium rank shop, additional Gems Store categories, purchase records, and voucher products. |
| **Ranks & moderation** | Rank catalogue, LuckPerms permission audit, rank upgrades, temporary MUTED overlays, warning history, freeze, kick, temporary/permanent bans, and staff access controls. |
| **Progression** | NPC quests, achievements, daily/weekly claims, premium kits, Jobs level perks, and persistent player vaults. |
| **World & PvP** | Spawn and random teleport, restricted premium flight area, passive mode, combat tagging, combat-log handling, timed Danger Zones, and staff-only zone-boundary/center-teleport tools. |
| **Vouchers** | One-use redeem codes and physical vouchers for Rupiah, Gems, ranks, configured crate keys, and configured item rewards. Includes expiry, claim tracking, and offline physical-voucher delivery. |
| **Administration** | Read-only rank/plugin permission audit, economy and shop-rate controls, transaction and voucher management, NPC placement, and diagnostic logging. |

Features that integrate with another plugin are available only when that integration is installed and enabled. See [Plugin dependencies](#plugin-dependencies).

## Compatibility

> [!IMPORTANT]
> **AzzamCore `0.1.0-alpha.1` targets Paper 26.3 only.** It is compiled against Paper API `26.3.build.277-stable` and declares `api-version: '26.3'` in its plugin descriptor. Do not install this JAR on Spigot, Bukkit, Folia, or a different Paper release and assume it is supported. Other server implementations or API versions require a separate compatibility check.

| Component | Requirement |
|---|---|
| Minecraft server software | **Paper 26.3** |
| Server Java runtime | **Java 25 or newer**; Paper 26.1+ requires Java 25. |
| Build JDK | JDK 25 or newer. |
| Apache Maven | Maven 3.9 or newer. |
| Plugin version | `0.1.0-alpha.1` |

The POM uses `maven.compiler.release=25`, so a JDK 25+ toolchain produces Java 25-compatible bytecode. Paper's runtime requirements are documented in the [Paper getting-started guide](https://docs.papermc.io/paper/getting-started/).

## Plugin dependencies

### Required to start AzzamCore

These plugins are declared under `depend` in `plugin.yml`:

- **[VaultUnlocked 2.21.1](https://modrinth.com/plugin/vaultunlocked/version/2.21.1)** — the Vault-compatible bridge distribution used by this server. Its Bukkit plugin descriptor registers the plugin name as **`Vault`**, so AzzamCore declares `Vault` under `depend` and checks for `Vault` at runtime. Do not install a second Vault implementation alongside it.
- **[PlayerPoints 3.3.5](https://modrinth.com/plugin/playerpoints/version/Jgohk2ua)** — the required Gems-balance API release, downloaded from Modrinth. AzzamCore checks the installed plugin version at startup.

A Vault-compatible **Economy provider** must also be registered with Bukkit's Services Manager. The VaultUnlocked distribution provides the Vault bridge/API; it does not create a player economy by itself. EssentialsX Economy is one possible provider, but another compatible provider can be used. AzzamCore checks for the Bukkit plugin name `Vault` at version 2.21.1 and PlayerPoints 3.3.5, then disables itself if either required integration or the Vault Economy service is unavailable.

> **PlayerPoints compatibility note:** Modrinth currently lists PlayerPoints 3.3.5 for Minecraft 26.2 and earlier versions, not 26.3. This project intentionally pins 3.3.5 as requested, but that combination still requires a Paper 26.3 staging test before production use.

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

### PlaceholderAPI values

When PlaceholderAPI is installed, AzzamCore registers the `azzamcore` expansion. TAB can use these exact placeholders:

| Placeholder | Value |
|---|---|
| `%azzamcore_cash_balance_formatted%` | Spendable Rupiah cash, formatted with the server's Rupiah formatter (and outstanding bank debt shown as a negative amount). |
| `%azzamcore_bank_balance_formatted%` | Bank savings balance, formatted as Rupiah. |

Check registration in the startup console, then test the values directly:

```text
/papi parse me %azzamcore_cash_balance_formatted%
/papi parse me %azzamcore_bank_balance_formatted%
```

## Installation

### Server requirements

Before installing the plugin, make sure the server is running **Paper 26.3** with **Java 25 or newer**. Confirm the actual runtime with `java -version` and check the Paper build in the startup log. AzzamCore is not declared compatible with Spigot, Bukkit, Folia, or other Paper API versions.

### Install the required economy plugins

1. Install **[VaultUnlocked 2.21.1](https://modrinth.com/plugin/vaultunlocked/version/2.21.1)**. Although the download is named VaultUnlocked, it registers in Bukkit as **`Vault`**; AzzamCore's required dependency is therefore `Vault`. Do not install a second Vault implementation alongside it.
2. Install **[PlayerPoints 3.3.5 from Modrinth](https://modrinth.com/plugin/playerpoints/version/Jgohk2ua)**. AzzamCore uses its API as the Gems balance provider and checks the installed version.
3. Install an actual **Vault-compatible Economy provider**. The VaultUnlocked `Vault` bridge is not an economy by itself. EssentialsX Economy is one supported option; another provider is acceptable if it registers the Vault Economy service before AzzamCore enables.
4. Add the optional integrations your server uses. LuckPerms is needed for rank-aware features and the DEV membership check; EconomyShopGUI is needed for the shop purchase/tax and dynamic-price integration; PlaceholderAPI and TAB provide the custom cash/bank placeholders. Jobs Reborn, CrazyCrates, ProtocolLib, LPC, and other integrations are optional and activate only when present.

> **Important:** PlayerPoints 3.3.5 is the requested pinned release, but its Modrinth listing does not advertise Paper 26.3 compatibility. Test it on a staging server before putting the economy into production.

### Install AzzamCore

1. Stop the Paper server before adding or replacing plugin JARs.
2. Place `AzzamCore-0.1.0-alpha.1.jar` directly in the server's `plugins/` directory. Do not put it inside `plugins/AzzamCore/`; that directory is generated by the plugin for its data files.
3. Start Paper and watch the console. AzzamCore must report that it enabled successfully. If it disables itself, check that the Vault plugin (provided by VaultUnlocked) and PlayerPoints are loaded and that a Vault Economy provider is registered.
4. After the first successful start, stop the server and review `plugins/AzzamCore/config.yml`, `rank-definitions.yml`, and `gems-shop.yml`. Merge your server's intended values before opening the relevant features to players.
5. Start the server again and test the core integrations with a staff account: Gems balance/exchange, cash and bank, rank catalogue, shop purchases, and any enabled optional integrations.

AzzamCore creates defaults for files that do not exist, but it **does not overwrite an existing `config.yml`**. When upgrading, merge newly introduced settings (for example `taxes.*`) into your existing file. Preserve the persistent ledgers listed below; they are live player/server data, not disposable defaults. Use a full server restart after replacing the JAR or changing plugin dependencies. Do not use `/reload` as a substitute for a restart.

## Configuration

On first start, AzzamCore creates its data directory at `plugins/AzzamCore/`. The main defaults live in the JAR resources and are copied when the corresponding file does not already exist.

| File | Purpose |
|---|---|
| `config.yml` | Exchange limits, voucher allowlists, independent shop/income tax settings, economy/bank rules, messages, moderation limits, shop-rate ranges, rewards, travel/spawn, combat, tips, and Jobs perk settings. |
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

### `config.yml` reference

Edit `plugins/AzzamCore/config.yml` while the server is stopped, then start the server again. Most settings are read from the live configuration; `/azzamcore reload` reloads supported AzzamCore settings without resetting player ledgers. Always check the startup log after changing a value. The tables below describe the shipped keys; values in an existing server config may intentionally differ.

| Section / key | What it controls | Shipped default |
|---|---|---:|
| `exchange.minimum-idr-per-gem` / `maximum-idr-per-gem` | Minimum and maximum Rupiah price generated for one Gem. | `640000` / `1920000` |
| `exchange.maximum-gems-per-transaction` | Upper limit for one Gems exchange. | `1000000` |
| `exchange.cooldown-threshold-gems` | Gems amount at which the large-exchange cooldown formula begins applying. | `1000` |
| `exchange.cooldown-rupiah-per-second` | Scale factor used by the exchange cooldown calculation. | `10000000000` |
| `vouchers.default-expiry` | Default expiry for newly issued vouchers; supports durations such as `30d`. | `30d` |
| `vouchers.code-groups` / `code-characters-per-group` | Number and length of groups in generated voucher codes. | `4` / `4` |
| `vouchers.crate-keys` | Allowlist mapping AzzamCore voucher IDs (`basic`, `royal`, `mythic`) to CrazyCrates virtual crate IDs. | `AzzamBasic`, `AzzamRoyal`, `AzzamMythic` |
| `vouchers.reward-items` | Server-defined item reward IDs and their material, amount, display name, and lore. | `starter-supplies`, `builder-pack` |
| `storage.flush-after-every-state-change` | Whether state changes are written immediately instead of waiting for a later flush. | `true` |
| `messages.core-prefix` / `messages.action-prefixes.*` | Prefixes used by admin replies and public security, info, economy, shop, reward, voucher, and rank messages. | Configured AzzamCore/Azzam domain prefixes |
| `messages.*-broadcast` | Text templates for automatic/manual exchange and shop-rate announcements. | See the shipped YAML |
| `moderation.helper-max-mute-duration` | Maximum mute duration for Helper. | `1h` |
| `moderation.max-player-mute-duration` | Maximum normal player mute duration for higher staff tiers. | `7d` |
| `moderation.muted-chat-message` | Notice shown when LPC blocks a muted player's message; `%time_remaining%` is replaced at runtime. | Two-line muted notice |
| `moderation.broadcast-message` | Shared moderation broadcast; supports `%moderator%`, `%action%`, `%target%`, and `%duration%`. | Configured template |
| `debug.enabled` | Enables optional diagnostic log output. Sensitive voucher codes and raw IP arguments are redacted. | `false` |
| `shop-buy-rate.initial-percent` | Initial daily buy-price multiplier relative to saved base prices. | `93.0` |
| `shop-buy-rate.daily-min-percent` / `daily-max-percent` | Independent UTC daily buy-rate range. | `93.0`–`95.0` |
| `shop-buy-rate.initial-sell-adjustment-percent` | Initial sell-side adjustment relative to the active buy rate. | `130.0` |
| `shop-buy-rate.daily-sell-min-adjustment-percent` / `daily-sell-max-adjustment-percent` | Independent UTC daily sell adjustment range. | `128.0`–`132.0` |
| `shop-buy-rate.manual-min-percent` / `manual-max-percent` | Bounds accepted by the manual `/azzamcore shop-rate set` command. | `90.0`–`110.0` |
| `rewards.daily-money` / `weekly-money` | Base daily and weekly Vault-cash rewards before rank bonuses and income routing. | `40` / `200` |
| `rewards.rank-bonuses.*` | Rank-specific daily and weekly cash reward values. | See each rank entry in the YAML |
| `audit.run-on-startup` / `startup-delay-ticks` | Runs the permission audit on startup and controls its delay so other plugins can register first. | `true` / `60` |
| `economy.cash-cap` | Maximum spendable Vault cash; qualifying server-income overflow is routed to the AzzamCore bank. | `1000000` |
| `economy.server-income-multiplier` | Multiplier applied to ordinary server-generated Vault deposits before configured income tax. Transfers and refunds are exempt. | `0.85` |
| `bank.account-opening-fee` / `account-required-quests` | One-time fee and completed-quest requirement to open a bank account. | `2000` / `2` |
| `bank.npc-name` / `bank.npc-display-format` | Banker NPC name and its display formatting. | `Banker` / `&6&l` |
| `bank.transfer-range-blocks` | Maximum distance for player-to-player bank transfers. | `8` |
| `bank.minimum-player-transfer` / `maximum-player-transfer` / `daily-player-transfer-limit` | Per-transfer and per-day bank transfer limits. | `100` / `25000` / `100000` |
| `travel.spawn-world` and `travel.spawn.*` | `/spawn` destination world, coordinates, yaw, and pitch. | `world`, `0, 72, 0` |
| `travel.rtp-world` / `rtp-cooldown-seconds` | World and cooldown for random teleport. | `world` / `300` |
| `travel.fly-region.*` | Rectangular X/Z bounds used by the permitted flight area. | `-32` to `32` on X and Z |
| `combat.enabled` / `tag-seconds` | Enables the combat policy and sets the combat-tag duration after a PvP hit. | `true` / `45` |
| `combat.allow-natural-portals-during-combat` | Whether natural Nether/End portals may be used while combat-tagged. | `false` |
| `combat.blocked-teleport-commands` | Command labels blocked during combat tagging. | Common teleport, home, spawn, warp, and back commands |
| `combat.logout-cash-penalty` | Cash debt applied for logging out while combat-tagged. | `500` |
| `combat.passive.*` | Base passive duration, cooldown, quit cooldown addition, death protection, and rank-specific durations/cooldowns. | `900s`, `3600s`, `300s`, `300s`; rank tiers are listed in YAML |
| `combat.utility-cooldowns.*` | `/feed` and `/heal` cooldowns. | `300s` / `600s` |
| `combat.danger-zone.*` | Automatic Danger Zone enablement, world, interval, duration, square half-size, spawn exclusion radius, announcement, and bossbar title. | Enabled; `world`; `1800s`; `420s`; `32` blocks; `96` blocks |
| `combat.death-cash-drop-*` | Fixed maximum and scaling threshold/percentage for cash notes dropped on death. | `500`; threshold `5000`; scale `10.0%` |
| `premium-kits.cash-payouts.*` | Gross Vault cash payout routed through AzzamCore when a configured premium kit is claimed. | `1200`–`3000` by rank |
| `tips.enabled` / `tips.interval-seconds` | Enables rotating public command tips and sets their interval. | `true` / `300` |
| `jobs-perks.enabled` / `level-tiers` | Enables the AzzamCore Jobs level perk bridge and its four milestone levels. | `true`; `10`, `25`, `50`, `100` |
| `taxes.shop-purchases.*` | Independent EconomyShopGUI purchase tax: enable switch, fixed percentage, and player receipt toggle. | `true`; `11.0%`; `true` |
| `taxes.vault-income.*` | Independent Vault-income withholding: enable switch, fixed percentage, and player receipt toggle. Applied after the existing income multiplier. | `true`; `5.0%`; `true` |

The `messages` strings use legacy `&` color codes or MiniMessage formatting. Keep YAML indentation intact when editing nested sections; a misplaced space can stop the whole configuration from loading. For item rewards, use valid Bukkit material names and keep IDs stable because vouchers refer to those IDs.

### Taxes

AzzamCore keeps purchase tax and income withholding in separate `config.yml` sections. PPN applies only to EconomyShopGUI purchases using the Vault/Rupiah economy. The income withholding is applied at the central Vault deposit boundary, so Jobs Reborn rewards and other Vault-backed server income share the same rules. Player-to-player cash transfers, bank movements, refunds, and Gems/PlayerPoints transactions are not taxed.

```yaml
taxes:
  shop-purchases:
    enabled: true
    rate-percent: 11.0
    notify-player: true
  vault-income:
    enabled: true
    rate-percent: 5.0
    notify-player: true
```

The shop receipt displays the **base price first**, then the PPN amount and the total charged. The income receipt displays the **gross payout first**, then the existing server-income adjustment, PPh withholding, and net payout. The existing 85% server-income multiplier is applied before the 5% withholding.

**Why 11% and 5%?** For ordinary non-luxury Indonesian taxable goods/services, the statutory 12% PPN rate is applied to an 11/12 tax base, producing an effective 11% amount. The first individual PPh 21 bracket is 5% on taxable income up to Rp60 million per year. Actual PPh 21 is progressive and depends on taxable income, allowances, and calculation periods; AzzamCore uses a fixed configurable game-economy percentage, not a legal tax calculator. See the Directorate General of Taxes' [PPN explanation](https://stats.pajak.go.id/id/siaran-pers/ppn-2025-kebijakan-baru-beban-pajak-tetap-ringan-untuk-masyarakat) and its [2026 PPh individual-rate guidance](https://www.pajak.go.id/gambar/publikasi/RvF19KarrOVldHC0SwCDa8gij3ONAeXn4z73uTQvKBYk6jgleDveAf1oCvmU0EKsfJzirUGyHdJvyIdmUXr8S4qXsYyxBeKfH5qRR34_LAiL?n=FAQ+SPT+Tahunan+Dokter+20261203.pdf).

> **Existing server config:** AzzamCore does not overwrite an existing `plugins/AzzamCore/config.yml`. When upgrading, manually merge the new `taxes.shop-purchases` and `taxes.vault-income` sections into your current file, or the code will use the documented fallback values.

### Important default values

The shipped `config.yml` includes these starting values. Your existing live config may contain different owner-approved values:

| Setting | Shipped default |
|---|---:|
| Exchange range | Rp 640,000–Rp 1,920,000 per Gem |
| Maximum Gems per exchange | 1,000,000 |
| Cash cap | Rp 1,000,000 |
| Server-generated Vault income multiplier | 0.85 (85%) |
| Shop purchase PPN | 11% of the displayed base price |
| Vault income withholding | 5% after the existing income multiplier |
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
| `/passive` / `/fly` | Toggle passive mode or rank-based flight. VIP+ flight is limited to the configured spawn area; MOD and above can fly anywhere. |
| `/fly speed` / `/fly speed <1-10 or reset>` | MOD and above can view/change their own fly speed. Levels 1-10 map to 10%-100%; `reset` restores the normal 10% speed. Lower ranks cannot use this setting. |
| `/playtime` / `/seen <player>` | View playtime or last-seen information. |

Staff moderation commands include `/warn`, `/warnings`, `/clearwarnings`, `/unwarn`, `/freeze`, `/unfreeze`, `/clearchat`, `/mute`, `/unmute`, `/kick`, `/tempban`, `/ban`, `/ban-ip`, `/unban`, and `/unban-ip`. Each has its own permission requirement; see `src/main/resources/plugin.yml` and the rank catalogue.

The `/azzamcore` command root is restricted to the console, server operators, and the configured DEV access policy. It contains administrative subcommands for rates, shop rates, vouchers, transactions, ranks, NPCs, bank administration, diagnostics, and permission audits. Use `/azzamcore help` in-game or from console for the current clickable help panel.

**Flight rank permissions:** keep `azzamcore.fly` on VIP+ for the existing spawn-only flight area. Grant MOD `azzamcore.fly`, `azzamcore.fly.unrestricted`, and `azzamcore.fly.speed` in LuckPerms; ADMIN, DEV, CO-OWNER, and OWNER inherit these through the existing MOD parent chain. Make sure the CommandWhitelist MOD group allows the `fly` command too. The shipped `rank-definitions.yml` is an audit/reference catalogue and does not edit your live LuckPerms groups automatically. AzzamCore also does not overwrite an existing `plugins/AzzamCore/rank-definitions.yml`, so merge the three MOD permission nodes into its existing MOD `required-permissions` list when upgrading.

Danger Zone administration is restricted by `azzamcore.dangerzone.manage`:

| Command | Description |
|---|---|
| `/azzamcore dangerzone status` | Check whether a Danger Zone is active and when the next event is due. |
| `/azzamcore dangerzone start` / `stop` | Manually start or stop the event. |
| `/azzamcore dangerzone teleport` | Privately display the active zone's two horizontal X/Z corners and show an interactive **Teleport to Center** chat button. Clicking it teleports the staff member to the active zone center. The button is revalidated when clicked, so an old message cannot target a stopped zone. |

## Building from source

### Requirements

- A copy of the AzzamCore source tree
- JDK 25 or newer
- Apache Maven 3.9 or newer
- Internet access to resolve Paper, LuckPerms, PlaceholderAPI, and Maven build dependencies

### Build

Open the AzzamCore source directory in a terminal and run:

```bash
mvn --version
mvn -U clean package
```

The POM pins the Paper API to `26.3.build.277-stable` and compiles with Java release 25. The resulting plugin JAR is:

```text
target/AzzamCore-0.1.0-alpha.1.jar
```

On Windows PowerShell, the same Maven command works from the repository root:

```powershell
mvn -U clean package
```

**Build-script note:** `build.js` and the normal `scripts/build.ps1` build no longer require a sibling `replacement-files/` folder; source-level audit inputs are committed under `src/test/resources/fixtures/`. Run `mvn -U clean package` first, then run `node build.js` from the repository root, or run `./scripts/build.ps1` on Windows PowerShell. The stricter live EconomyShopGUI/CrazyCrates overlay checks are opt-in with `./scripts/build.ps1 -FullDistributionAudit` and require the complete AZZAM SERVER distribution.

## Troubleshooting

| Symptom | What to check |
|---|---|
| AzzamCore fails with `Unknown/missing dependency [Vault]` | Confirm VaultUnlocked is installed and its Bukkit plugin name is `Vault`; AzzamCore depends on `Vault`, not the download/display name `VaultUnlocked`. |
| AzzamCore disables itself on startup | Confirm that `Vault` (provided by VaultUnlocked) and PlayerPoints are enabled and that a Vault-compatible Economy provider is registered. Read the first AzzamCore startup exception in the console. |
| Rank shop or rank moderation is unavailable | Confirm LuckPerms is installed, enabled, and that the expected groups/permissions exist. |
| Cash/bank values do not appear in TAB | Install and enable PlaceholderAPI and TAB. Confirm the console reports that the `azzamcore` expansion registered, then test `%azzamcore_cash_balance_formatted%` and `%azzamcore_bank_balance_formatted%` with `/papi parse me`. |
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

**AzzamCore 0.1.0-alpha.1 · AZZAM SERVER · Paper 26.3**

</div>
