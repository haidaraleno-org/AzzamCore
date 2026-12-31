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

AzzamCore works with the economy, permissions, shop, and progression plugins already used by AZZAM SERVER.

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

- **[VaultUnlocked 2.21.1](https://modrinth.com/plugin/vaultunlocked/version/2.21.1)** — installs the Vault compatibility bridge required by AzzamCore. Do not install the original Vault plugin alongside it.
- **[PlayerPoints 3.3.5](https://modrinth.com/plugin/playerpoints/version/Jgohk2ua)** — the required Gems-balance API release, downloaded from Modrinth. AzzamCore checks the installed plugin version at startup.

You must also install an **Economy provider** that works with VaultUnlocked. The bridge connects plugins to an economy; it does not create player balances itself. EssentialsX Economy is one option. When using EssentialsX with VaultUnlocked, install [EssentialsUnlocked](https://modrinth.com/project/essentialsunlocked) as the compatibility adapter.

> **PlayerPoints compatibility note:** Modrinth currently lists PlayerPoints 3.3.5 for Minecraft 26.2 and earlier versions, not 26.3. This project intentionally pins 3.3.5 as requested, but that combination still requires a Paper 26.3 staging test before production use.

### Optional integrations

These are declared as soft dependencies or optional integrations. Install only the ones used by your server:

| Plugin | Used for |
|---|---|
| **[LuckPerms](https://luckperms.net/download)** | Rank audit, rank purchases/upgrades, temporary rank/mute management, and permission-based staff hierarchy. |
| **[EssentialsX](https://hangar.papermc.io/EssentialsX/Essentials)** (`Essentials`) / [EssentialsUnlocked](https://modrinth.com/project/essentialsunlocked) | Existing Essentials commands, kits, and a possible Vault economy provider. |
| **[LPC](https://modrinth.com/mod/lpc-free)** | Chat-side mute enforcement using the `lpc.muted` permission. |
| **[TAB](https://www.spigotmc.org/resources/tab.57806/)** + **[PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/)** | Custom cash/bank placeholders in TAB. PlaceholderAPI is optional; the custom expansion is registered only when it is enabled. |
| **[ProtocolLib](https://github.com/dmulloy2/ProtocolLib/releases)** | Optional per-viewer NPC head/look presentation. NPC dialogue uses ordinary inventory GUIs and does not require ProtocolLib. |
| **[CoreProtect](https://coreprotect.net/)** | Optional server integration/load-order compatibility. |
| **[Jobs Reborn](https://www.spigotmc.org/resources/jobs-reborn.4216/)** (`Jobs`) | Optional level-up utility perk integration. Jobs remains the profession/XP system. |
| **[EconomyShopGUI](https://www.spigotmc.org/resources/economyshopgui.69927/)** / [EconomyShopGUI-Premium](https://www.spigotmc.org/resources/economyshopgui-premium.104414/) | Dynamic shop price updates and the existing shop configuration integration. |
| **[AuctionHouse (choose your installed edition)](https://www.spigotmc.org/search/?query=AuctionHouse)** | Rank-based listing entitlements when used by the server. |
| **[QuickShop-Hikari](https://modrinth.com/plugin/quickshop-hikari)** | Rank-based shop limits when used by the server. |
| **[CrazyCrates](https://hangar.papermc.io/CrazyCrew/CrazyCrates)** | Required only for crate-key purchases and Crate Key Voucher redemption. Crate IDs must match the allowlist in `config.yml`. |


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

1. Install **[VaultUnlocked 2.21.1](https://modrinth.com/plugin/vaultunlocked/version/2.21.1)**. This provides the Vault bridge AzzamCore needs. Do not install the original Vault plugin beside it.
2. Install **[PlayerPoints 3.3.5](https://modrinth.com/plugin/playerpoints/version/Jgohk2ua)** for Gems balances.
3. Install a VaultUnlocked-compatible Economy provider. For an EssentialsX-based economy, install [EssentialsX](https://hangar.papermc.io/EssentialsX/Essentials) and [EssentialsUnlocked](https://modrinth.com/project/essentialsunlocked).
4. Install only the optional integrations your server uses, such as [LuckPerms](https://luckperms.net/download), [EconomyShopGUI](https://www.spigotmc.org/resources/economyshopgui.69927/), [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/), [TAB](https://www.spigotmc.org/resources/tab.57806/), [Jobs Reborn](https://www.spigotmc.org/resources/jobs-reborn.4216/), [CrazyCrates](https://hangar.papermc.io/CrazyCrew/CrazyCrates), [ProtocolLib](https://github.com/dmulloy2/ProtocolLib/releases), and [LPC](https://modrinth.com/mod/lpc-free).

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
| `bank.npc-name` / `bank.npc-display-format` | Banker NPC name and its display formatting. | `Banker` / `<gold><bold>` |
| `bank.transfer-range-blocks` | Maximum distance for player-to-player bank transfers. | `8` |
| `bank.minimum-player-transfer` / `maximum-player-transfer` / `daily-player-transfer-limit` | Per-transfer and per-day bank transfer limits. | `100` / `25000` / `100000` |
| `travel.spawn-world` and `travel.spawn.*` | `/spawn` destination world, coordinates, yaw, and pitch. | `world`, `0, 72, 0` |
| `travel.rtp-world` / `rtp-cooldown-seconds` | World and cooldown for random teleport. | `world` / `300` |
| `travel.fly-region.*` | Rectangular X/Z bounds used by the permitted flight area. | `-32` to `32` on X and Z |
| `combat.enabled` / `tag-seconds` | Enables the combat policy and sets the combat-tag duration after a PvP hit. | `true` / `45` |
| `combat.allow-natural-portals-during-combat` | Whether natural Nether/End portals may be used while combat-tagged. | `false` |
| `combat.blocked-teleport-commands` | Command labels blocked during combat tagging. EssentialsX `/tp` is the sole exception for players with `essentials.tp` (MOD+ by default); other teleport commands remain blocked. | Common home, spawn, warp, and back commands |
| `combat.logout-cash-penalty` | Cash debt applied for logging out while combat-tagged. | `500` |
| `combat.passive.*` | Base passive duration, cooldown, quit cooldown addition, death protection, and rank-specific durations/cooldowns. | `900s`, `3600s`, `300s`, `300s`; rank tiers are listed in YAML |
| `combat.utility-cooldowns.*` | `/feed` and `/heal` cooldowns. | `300s` / `600s` |
| `combat.danger-zone.*` | Automatic Danger Zone enablement, world, interval, duration, square half-size, spawn exclusion radius, announcement, and bossbar title. | Enabled; `world`; `1800s`; `420s`; `32` blocks; `96` blocks |
| `combat.death-cash-drop-*` | Death cash-note base maximum, scaling threshold/percentage, and absolute maximum. | up to Rp `500` at/below Rp `1,000`; `10%` of cash above that threshold; hard cap Rp `5,000` |
| `combat.explosive-attribution-block-seconds` | How long player-placed/interacted TNT, respawn anchors, beds, End Crystals, TNT minecarts, and player-ignited Creepers retain attribution for combat tagging. | `1200s` |
| `premium-kits.cash-payouts.*` | Gross Vault cash payout routed through AzzamCore when a configured premium kit is claimed. | `1200`–`3000` by rank |
| `tips.enabled` / `tips.interval-seconds` | Enables rotating public command tips and sets their interval. | `true` / `300` |
| `jobs-perks.enabled` / `level-tiers` | Enables the AzzamCore Jobs level perk bridge and its four milestone levels. | `true`; `10`, `25`, `50`, `100` |
| `taxes.shop-purchases.*` | Independent EconomyShopGUI purchase tax: enable switch, fixed percentage, and player receipt toggle. | `true`; `11.0%`; `true` |
| `taxes.vault-income.*` | Independent Vault-income withholding: enable switch, fixed percentage, and player receipt toggle. Applied after the existing income multiplier. | `true`; `5.0%`; `true` |

The `messages` strings use MiniMessage formatting. Existing configurations that still use legacy `&` or `§` color codes remain supported. Keep YAML indentation intact when editing nested sections; a misplaced space can stop the whole configuration from loading. For item rewards, use valid Bukkit material names and keep IDs stable because vouchers refer to those IDs.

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
| `/azzamcore troll <action>` | MOD+ **Mischief Protocol**. `fakejoin`, `fakeleave`, and `fakedeath` use fictional Minecraft-style names; `fakeadvancement` and `fakechallenge` broadcast native-style progression notices; `fakechat` broadcasts a normal-looking chat line from a fictional username; `fakewhisper` sends a fictional player's private-message line; and `fakeactionbar` uses the real action-bar HUD channel. `fakeop` shows neutral-gray server feedback without granting operator status. `fakecrash` disconnects the selected player through Minecraft's normal disconnect screen; it does not crash the client process. `scare` and `lightning` are visual effects only. |

Staff moderation commands include `/warn`, `/warnings`, `/clearwarnings`, `/unwarn`, `/freeze`, `/unfreeze`, `/clearchat`, `/mute`, `/unmute`, `/kick`, `/tempban`, `/ban`, `/ban-ip`, `/unban`, and `/unban-ip`. Each has its own permission requirement; see the installed plugin permissions and the rank catalogue.

The `/azzamcore` command root is restricted to the console, server operators, and the configured DEV access policy; MOD+ can access only `/azzamcore troll`. Root help displays only subcommand names, with no full command paths or argument placeholders. Click a name to suggest its route, enter the subcommand to see its required arguments, and use Tab to complete available subcommands and arguments.

**Flight rank permissions:** keep `azzamcore.fly` on VIP+ for the existing spawn-only flight area. Grant MOD `azzamcore.fly`, `azzamcore.fly.unrestricted`, and `azzamcore.fly.speed` in LuckPerms; ADMIN, DEV, CO-OWNER, and OWNER inherit these through the existing MOD parent chain. Make sure the CommandWhitelist MOD group allows the `fly` command too. The shipped `rank-definitions.yml` is a reference catalogue and does not edit your live LuckPerms groups automatically. AzzamCore also does not overwrite an existing `plugins/AzzamCore/rank-definitions.yml`, so merge the three MOD permission nodes into its existing MOD `required-permissions` list when upgrading.

**Combat `/tp` exception and Mischief Protocol:** only MOD and higher should receive `essentials.tp` and `azzamcore.troll` in LuckPerms. The `/tp` exception applies only when the command is used by a sender who actually has `essentials.tp`; home, spawn, warp, back, and other teleport routes remain blocked while combat-tagged. Add `tp` and `azzamcore` to the CommandWhitelist `mod.commands` list if they are not already present. The root remains restricted: MOD+ may use only `/azzamcore troll`; DEV/OP/console retain the administrative subcommands. When upgrading an existing server, merge `essentials.tp` and `azzamcore.troll` into the live MOD `required-permissions` list in `plugins/AzzamCore/rank-definitions.yml`; also merge the new death-drop values (`death-cash-drop-scale-threshold: 1000` and `death-cash-drop-hard-maximum: 5000`) under `combat` in `plugins/AzzamCore/config.yml`. AzzamCore does not overwrite existing configuration files.

Danger Zone administration is restricted by `azzamcore.dangerzone.manage`:

| Command | Description |
|---|---|
| `/azzamcore dangerzone status` | Check whether a Danger Zone is active and when the next event is due. |
| `/azzamcore dangerzone start` / `stop` | Manually start or stop the event. |
| `/azzamcore dangerzone teleport` | Privately display the active zone's two horizontal X/Z corners and show an interactive **Teleport to Center** chat button. Clicking it teleports the staff member to the active zone center. The button is revalidated when clicked, so an old message cannot target a stopped zone. |

## Building from source

### Requirements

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


### Prepare release assets

The release preparation helper is distributed separately in the dedicated **AzzamCore Release Tools** folder, outside this source checkout. It reads the version from the POM, runs the normal build, and copies only the plugin JAR and its SHA-256 sidecar into its own `artifacts` directory. It does not create or push a Git tag, and it does not publish a GitHub release.

Run it from the separate `release-tools` directory:

```powershell
.\release.ps1 -ProjectPath "C:\path\to\AzzamCore"
```

The current source version is `0.1.0-alpha.1`, so the suggested tag is `v0.1.0-alpha.1`. Create and push that tag manually, then draft the GitHub pre-release and upload the JAR plus checksum yourself.

## Troubleshooting

| Symptom | What to check |
|---|---|
| AzzamCore disables itself on startup | Confirm that `Vault` (provided by VaultUnlocked) and PlayerPoints are enabled and that a Vault-compatible Economy provider is registered. Read the first AzzamCore startup exception in the console. |
| Rank shop or rank moderation is unavailable | Confirm LuckPerms is installed, enabled, and that the expected groups/permissions exist. |
| `/shop` opens the same command as `/quickshop` | QuickShop-Hikari registers `/quickshop` permanently and includes `/shop` in its default `custom-commands` aliases. Remove `shop` from `plugins/QuickShop-Hikari/config.yml` under `custom-commands`, then fully restart the server. `/shop` can then be provided by another shop plugin such as EconomyShopGUI. |
| Cash/bank values do not appear in TAB | Install and enable PlaceholderAPI and TAB. Confirm the console reports that the `azzamcore` expansion registered, then test `%azzamcore_cash_balance_formatted%` and `%azzamcore_bank_balance_formatted%` with `/papi parse me`. |
| Gems Store crate-key products are unavailable | Install CrazyCrates and verify the crate ID matches one of `vouchers.crate-keys` in AzzamCore's `config.yml`. |
| `/shop` prints unexpected help or usage options | Check the AzzamCore startup log for the registered `/shop` owner, EconomyShopGUI's `commands.shop`/`shop-commands`, DeluxeMenus aliases, and the server-level `commands.yml` alias. In `plugins/EconomyShopGUI/config.yml`, make sure `commands.shop: true` and that `shop-commands` includes `shop` (or is empty to use the default). In the server-root `commands.yml`, remove an unintended `aliases.shop` override; when you intentionally need to force EconomyShopGUI ownership, use `EconomyShopGUI:shop $1-` (or `EconomyShopGUI-Premium:shop $1-` for Premium) under the `aliases.shop` list. Also verify the player has the intended `EconomyShopGUI.shop.all` or section permission. AzzamCore does not register `/shop`; its EconomyShopGUI integration changes numeric `buy:` and `sell:` prices only. |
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
