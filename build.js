#!/usr/bin/env node
'use strict';

// Add a source-level command registry audit and run the same pure completion scenarios used by the PowerShell build.
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const projectRoot = __dirname;
// Resolve production classes from src/main/<area> folders, with core classes directly in src/main/core.
// Keep build.js self-contained by reading immutable audit fixtures committed with the AzzamCore source.
const auditFixtureRoot = path.join(projectRoot, 'src', 'test', 'resources', 'fixtures');
const readAuditFixture = (...segments) => fs.readFileSync(path.join(auditFixtureRoot, ...segments), 'utf8');
const pluginSourcePath = path.join(projectRoot, 'src', 'main', 'core', 'AzzamCorePlugin.java');
const completionTestPath = path.join(projectRoot, 'src', 'test', 'java', 'azzam', 'core', 'CommandCompletionSelfTest.java');
const pluginSource = fs.readFileSync(pluginSourcePath, 'utf8');
// Keep configurable player-facing text on a visual-only MiniMessage resolver.
const miniMessageTextSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'util', 'MiniMessageText.java'), 'utf8');
// Guard Adventure resolver imports and short MiniMessage decoration aliases against compiler/format regressions.
if (!miniMessageTextSource.includes('net.kyori.adventure.text.minimessage.tag.resolver.TagResolver')
    || !miniMessageTextSource.includes('net.kyori.adventure.text.minimessage.tag.resolver.Placeholder')
    || !miniMessageTextSource.includes('"bold", "b", "strikethrough", "st"')
    || !miniMessageTextSource.includes('"italic", "em", "i", "obf"')
    || !miniMessageTextSource.includes('"reset", "r"')) {
  throw new Error('MiniMessage must use the Adventure resolver packages and recognize common short formatting aliases.');
}
const completionTest = fs.readFileSync(completionTestPath, 'utf8');
// Count completion scenarios from the actual test source for accurate developer-facing build output.
const completionScenarioCount = [...completionTest.matchAll(/\bs\("[^"]+"/g)].length;
// Fail fast if Build 11's transaction-rate hook, bulk limits, or public prefix are accidentally removed.
const configSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'config.yml'), 'utf8');
const menuSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'economy', 'EconomyMenuService.java'), 'utf8');
// Verify the rank-shop offer filter and the debit/refund service together.
const rankUpgradeSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'rank', 'RankUpgradeService.java'), 'utf8');
const rateFiles = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'shop', 'ShopBuyPriceFileService.java'), 'utf8');
const rateTransformer = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'shop', 'ShopBuyPriceFileTransformer.java'), 'utf8');
const rateService = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'shop', 'BuyPriceRateService.java'), 'utf8');
// Audit the committed LuckPerms contract fixture instead of requiring a sibling deployment overlay.
const luckPermsConfig = readAuditFixture('build-audit', 'plugins', 'LuckPerms', 'config.yml');
const auditSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'rank', 'LuckPermsRankAuditor.java'), 'utf8');
// Ensure the permission classifier stays narrow and the explicitly required ADMIN access is protected.
const auditPolicySource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'rank', 'PluginPermissionAuditPolicy.java'), 'utf8');
// Verify Build 11's per-rank comma-ready audit summary and inheritance de-duplication.
const rankAuditSummarySource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'rank', 'RankPermissionAuditSummary.java'), 'utf8');
const pluginManifest = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'plugin.yml'), 'utf8');
// Verify the current premium price schedule and slow-money rank fixture contract.
// Compare the canonical source registry with the committed test snapshot, without reading outside the repository.
const rankDefinitions = readAuditFixture('plugins', 'AzzamCore', 'rank-definitions.yml');
// Compare the canonical source registry with the committed test snapshot to stop rank prices/benefits drifting apart.
const sourceRankDefinitions = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'rank-definitions.yml'), 'utf8');
// Keep the six expected AuctionHouse limits in a source-controlled audit fixture.
const auctionHousePermissions = readAuditFixture('build-audit', 'plugins', 'AuctionHouse', 'permissions.yml');
// Use the checked-in EssentialsX snapshot for cash and command policy checks.
const essentialsConfig = readAuditFixture('plugins', 'Essentials', 'config.yml');
// Use the checked-in EssentialsX kit snapshot for starter and premium payout checks.
const essentialsKits = readAuditFixture('plugins', 'Essentials', 'kits.yml');
// Check the required Jobs integration note from a committed audit fixture, not an external docs folder.
const jobsGuide = readAuditFixture('build-audit', 'docs', 'JOBS-REBORN-5.2.6.7.md');
// Inspect the actual Vault proxy source rather than looking for its implementation inside the Paper plugin entry point.
const cashRouterSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'bank', 'VaultCashRouter.java'), 'utf8');
// Validate the new NPC protection, per-viewer presentation, and Bedrock-safe dialogue implementation.
const npcDialogueSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'npc', 'NpcDialogueMenuService.java'), 'utf8');
const npcPresentationSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'npc', 'NpcPresentationService.java'), 'utf8');
const bankNpcSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'bank', 'BankNpcService.java'), 'utf8');
// Protect the expanded bank GUI and account-sensitive TAB scoreboard placeholder against regressions.
const bankMenuSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'bank', 'BankMenuService.java'), 'utf8');
const mischiefSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'mischief', 'MischiefProtocolService.java'), 'utf8');
const placeholderSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'placeholder', 'AzzamPlaceholderExpansion.java'), 'utf8');
// Enforce ordinary NPC role labels while keeping each staff-facing reference distinct.
const questNpcSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'quest', 'QuestService.java'), 'utf8');
// Keep the bank contract in the embedded AzzamCore configuration fixture.
const bankConfigOverlay = readAuditFixture('plugins', 'AzzamCore', 'config.yml');
// Validate persisted NPC placements, admin bank operations, cash vouchers, and repeating combat/passive action bars.
const npcLocationStoreSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'npc', 'NpcLocationStore.java'), 'utf8');
const combatSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'combat', 'CombatService.java'), 'utf8');
const combatMathSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'combat', 'CombatPolicyMath.java'), 'utf8');
// Audit the uniquely named Mischief Protocol module and its nested permission-aware completions.
const completionSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'core', 'CommandCompletionEngine.java'), 'utf8');
// Retain the existing cash-ledger and message-tip source checks after the prank audit was reorganized.
const bankServiceSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'bank', 'BankService.java'), 'utf8');
const moneyLimitsSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'economy', 'MoneyLimits.java'), 'utf8');
const tipsSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'tips', 'TipsService.java'), 'utf8');
// Audit the MOD+-only Mischief Protocol, fictional-name chat pranks, and native disconnect-screen simulation.
if (pluginSource.includes('register("troll"')
    || !pluginSource.includes('case "troll" -> { if (mischiefProtocol != null)')
    || !pluginSource.includes('hasMischiefAccess(sender)')
    || !pluginManifest.includes('azzamcore.troll') || !sourceRankDefinitions.includes('- azzamcore.troll')
    || !mischiefSource.includes('/azzamcore troll') || !mischiefSource.includes('fakeop')
    || !mischiefSource.includes('fakeadvancement') || !mischiefSource.includes('fakechallenge')
    || !mischiefSource.includes('fakewhisper') || !mischiefSource.includes('FICTIONAL_USERNAME')
    || !mischiefSource.includes('strikeLightningEffect')
    || mischiefSource.includes('setOp(') || mischiefSource.includes('banPlayer(') || mischiefSource.includes('kickPlayer(')
    || !completionSource.includes('area.equals("troll")') || !completionSource.includes('"fakeadvancement"')
    || !completionSource.includes('args.length == 0) args = new String[]{""}')
    || !mischiefSource.includes('case "fakecrash" -> target.kick(')) {
  throw new Error('Mischief Protocol must keep its /azzamcore troll permission gate, safe fictional names, and complete argument suggestions.');
}
// Fakecrash uses Paper's normal kick/disconnect flow to show the real vanilla disconnect screen, without modifying player data or crashing the client.
const fakeCrashSection = mischiefSource.split('case "fakecrash" -> target.kick(')[1]?.split('case "scare" -> {')[0] || '';
if (!fakeCrashSection.includes('Internal Exception: java.io.IOException') || fakeCrashSection.includes('.damage(')
    || fakeCrashSection.includes('setHealth(') || fakeCrashSection.includes('setOp(')) {
  throw new Error('Mischief Protocol fakecrash must use the normal disconnect screen and avoid player-state mutation.');
}
if (bankServiceSource.includes('VaultBridge') || !bankServiceSource.includes('MoneyLimits.MAX_EXACT_INTEGER_AMOUNT')
    || !moneyLimitsSource.includes('MAX_EXACT_INTEGER_AMOUNT = 9_007_199_254_740_991L')) {
  throw new Error('BankService must use the shared exact-integer money limit without a VaultBridge dependency.');
}
// Require the requested physical voucher give command to be routed, documented and backed by the delivery service.
if (!pluginSource.includes('case "voucher" -> handleVoucher')
    || !pluginSource.includes('if (action.equals("give"))')
    // The source contract includes both legacy and new catalog-bound physical voucher kinds.
    || !pluginSource.includes('/azzamcore voucher give <player|*|**> <cash-voucher|gems-voucher|rank-voucher|crate-key-voucher|reward-voucher> <value>')
    || !pluginSource.includes('voucherItems.give(target, kind, value, sender.getName())')) {
  throw new Error('/azzamcore voucher give must be registered, documented and deliver a physical voucher item.');
}
if (!pluginSource.includes('town-steward|prospector|guard')
    || !pluginSource.includes('banker|town-steward|prospector|guard|all')) {
  throw new Error('Staff-facing NPC commands must expose the unique NPC references.');
}
// Keep in-world labels conventional and ensure the AzzamCore source config matches its install overlay.
if (!questNpcSource.includes('\"town\", \"Town Guide\", \"mining\", \"Miner\", \"guardian\", \"Guard\"')
    || !configSource.includes('npc-name: Banker') || !bankConfigOverlay.includes('npc-name: Banker')
    || !configSource.includes('account-required-quests: 2') || !bankConfigOverlay.includes('account-required-quests: 2')) {
  throw new Error('NPC role labels or the Banker account-creation config overlay drifted from the approved Build 11 setup.');
}

const mustContain = [
  [configSource, 'maximum-gems-per-transaction: 1000000', 'one-million Gems maximum'],
  [configSource, 'cooldown-threshold-gems: 1000', '1,000-Gem cooldown threshold'],
  [configSource, 'action-prefixes:', 'dedicated message action identities'],
  [menuSource, 'private static final int MINUS_64_SLOT', 'minus-64 GUI control'],
  [menuSource, 'private static final int PLUS_64_SLOT', 'plus-64 GUI control'],
  [menuSource, 'private static final int EXCHANGE_CONFIRM_SLOT = 31', 'confirm item directly below emerald'],
  [rateFiles, 'resolve("shops")', 'live EconomyShopGUI shop file directory'],
  [rateFiles, 'reloadEconomyShopGui', 'shop menu reload after repricing'],
  [rateTransformer, 'previousAppliedPrice', 'non-compounding base-price ledger'],
  [rateTransformer, 'sellPercent', 'independent sell-price transformation'],
  [rateFiles, 'sellEntries', 'sell-price application coverage'],
  [rateService, 'currentSellAdjustmentPercent', 'separate sell-rate adjustment'],
  [rateService, 'effectiveSellPercent', 'sell price follows buy rate plus independent adjustment'],
  // Changed: the source persists the initial rate under the explicit UTC rollover date variable.
  [rateService, 'save(utcRolloverDate, initialBuy, initialSell, "initial-default")', 'initial persisted rate uses configured buy/sell defaults'],
  [rateService, 'randomPercent("daily-min-percent", "daily-max-percent", "93.0", "95.0")', 'safe first-install fallback for daily buy rates'],
  [pluginSource, 'shopBuyRates.setChangeListener(this::announceShopRateChange)', 'live updater attached before UTC roll'],
  [pluginSource, 'shopBuyRates.rollIfUtcDayChanged()', 'first UTC rate roll after updater attachment'],
  [rateService, 'consoleOverride ? BuyPriceRateMath.parseNonNegativePercent(input)', 'unbounded console-only percentage override'],
  [pluginSource, 'core-prefix', 'staff command prefix configuration'],
  [pluginSource, 'CoreCommandAccessPolicy.canUse', 'OP/DEV-and-ownership /azzamcore hard gate'],
  [pluginSource, 'getInheritedGroups(user.getQueryOptions())', 'actual DEV group membership (not wildcard permissions)'],
  [pluginSource, 'onRestrictedCoreCommand(PlayerCommandPreprocessEvent event)', 'preprocess-level /azzamcore denial'],
  [pluginSource, 'onPlayerCommandSend(PlayerCommandSendEvent event)', 'hide /azzamcore from unauthorized client command tree'],
  [pluginSource, 'register("seen"', 'premium custom /seen command registration'],
  [pluginSource, 'sender.isOp()', 'operator-only command access fallback'],
  [pluginSource, 'register("playtime", "View your accumulated survival playtime.", null)', 'public player playtime command'],
  [pluginSource, 'register("vault"', 'premium persistent vault command'],
  [menuSource, 'openRankConfirmation', 'Gems rank purchase confirmation GUI'],
  [menuSource, 'rankUpgradeService.purchase(player, rankId, points)', 'Gems-backed permanent rank purchase'],
  [menuSource, 'rankUpgradeService.availableOffers(player)', 'rank-shop filters to eligible upward offers'],
  [rankUpgradeSource, '.filter(rank -> rank.weight() > currentWeight)', 'rank purchase offers exclude same/lower ranks'],
  [pluginSource, 'sendDomain(sender, "shop"', 'structured shop-rate status output'],
  [pluginSource, 'broadcastDomain("security"', 'action-specific moderation broadcast prefix'],
  [configSource, 'run-on-startup: true', 'automatic startup audit enabled by default'],
  [pluginSource, 'scheduleStartupRankAudit()', 'startup audit scheduling'],
  [pluginSource, 'handleRank(Bukkit.getConsoleSender(), new String[]{\"audit\"})', 'startup audit uses the normal console command handler'],
  [auditSource, 'apply-default-negated-permissions-before-wildcards', 'live LuckPerms wildcard config verification'],
  [auditSource, 'collectPermissionGrants(dev, new HashSet<>())', 'stored DEV grant-pattern evaluation'],
  [auditSource, 'apply-default-negated-permissions-before-wildcards', 'LuckPerms wildcard order audit'],
  [auditPolicySource, 'grim.alerts', 'Grim alerts remain permitted for ADMIN'],
  [auditPolicySource, 'worldedit.', 'WorldEdit remains outside DEV-only classification']
];
// The audit must emit grouped, copy-ready rank permissions and summarize parent inheritance rather than repeating every grant.
if (!auditSource.includes('RankPermissionAuditSummary.evaluate(')
    || !auditSource.includes('collectAncestorRequiredPermissions')
    || !auditSource.includes('RankPermissionAuditSummary.formatInheritance(')
    || !rankAuditSummarySource.includes('[INHERITANCE]')
    || !rankAuditSummarySource.includes('copy-ready, comma-separated')
    || !rankAuditSummarySource.includes('directOnlyPermissions')
    || !rankAuditSummarySource.includes('ancestorRequiredPermissions')
    || !rankAuditSummarySource.includes('inheritedPermissionsBySource')
    || !rankAuditSummarySource.includes('redundantDirectGrants')
    || !rankAuditSummarySource.includes('Remove duplicate direct grants:')) {
  throw new Error('Build 11 rank audit must group missing permissions by rank and collapse inherited grants.');
}
if (!essentialsConfig.includes('heal: 600') || !essentialsConfig.includes('feed: 300')
    || !essentialsConfig.includes('command-cooldown-persistence: true')) {
  throw new Error('Build 11 /heal and /feed must have separate persistent cooldowns.');
}
// Ensure /repair shares the persistent cooldown policy and only MOD+ ranks receive the narrow EssentialsX bypasses.
if (!essentialsConfig.includes('repair: 600')
    || !sourceRankDefinitions.includes('essentials.commandcooldowns.bypass.feed')
    || !sourceRankDefinitions.includes('essentials.commandcooldowns.bypass.heal')
    || !sourceRankDefinitions.includes('essentials.commandcooldowns.bypass.repair')) {
  throw new Error('Build 11 /repair and MOD+ cooldown-bypass requirements are incomplete.');
}
// Protect the requested bank transfer overview and the red N/A/green-balance scoreboard state.
if (!bankMenuSource.includes('Bank transfer') || !bankMenuSource.includes('accountCreatedAt')
    || !bankMenuSource.includes('/bank transfer ')
    || !placeholderSource.includes('case "bank_scoreboard"')
    || !placeholderSource.includes('<red>[N/A]')
    || !placeholderSource.includes('bank.hasAccount(player.getUniqueId())') || !placeholderSource.includes('? "<green>" +')) {
  throw new Error('Build 11 bank GUI transfer/information or account-sensitive scoreboard formatting is incomplete.');
}
// Validate the realistic Mischief Protocol output channels and keep real-player lookup limited to actual targets.
if (!mischiefSource.includes('Component.text("<" + name + "> " + message, NamedTextColor.WHITE)')
    || !mischiefSource.includes('actionBarTarget.sendActionBar(Component.text(message, NamedTextColor.WHITE))')
    || !mischiefSource.includes('NamedTextColor.DARK_PURPLE')
    || !mischiefSource.includes('"Made " + target.getName() + " a server operator", NamedTextColor.GRAY')
    || !mischiefSource.includes('if (!action.equals("fakeop")) success(sender, action, target.getName())')
    || !mischiefSource.includes('case "fakecrash" -> target.kick(Component.text(')) {
  throw new Error('Mischief Protocol must use vanilla-looking chat/action-bar channels, challenge styling, and neutral fake-op feedback.');
}
// Assert the bank screen uses the matching five-row mirrored deposit/withdraw layout without changing transaction handlers.
for (const slot of ['setItem(4,', 'setItem(10,', 'setItem(12,', 'setItem(13,', 'setItem(14,', 'setItem(16,', 'setItem(22,', 'setItem(28,', 'setItem(30,', 'setItem(31,', 'setItem(32,', 'setItem(34,', 'setItem(40,']) {
  if (!bankMenuSource.includes(slot)) throw new Error(`The redesigned symmetric bank GUI is missing ${slot}.`);
}
// Release preparation is maintained in the separate Release Tools package, not in the plugin source tree.
// Ensure public achievements and the colored clickable administrator help are registered and executable.
if (!pluginSource.includes('register("achievements"')
    || !pluginSource.includes('case "achievements" -> handleAchievements')
    || !pluginSource.includes('ClickEvent.suggestCommand(command)')
    || !tipsSource.includes('new Tip("Passive mode"')) {
  throw new Error('Build 11 achievements/help/tips command wiring is incomplete.');
}

for (const [source, marker, label] of mustContain) if (!source.includes(marker)) throw new Error(`Build 11 contract missing: ${label}`);
if (!luckPermsConfig.includes('apply-wildcards: true') || !luckPermsConfig.includes('apply-default-negated-permissions-before-wildcards: false')) throw new Error('LuckPerms DEV wildcard configuration must be true/false respectively.');
// CommandWhitelist is optional; build.ps1 audits its live config only when the plugin JAR is present.
const commandWhitelistAuditSource = fs.readFileSync(path.join(projectRoot, 'src', 'test', 'java', 'azzam', 'core', 'rank', 'CommandWhitelistAudit.java'), 'utf8');
if (!commandWhitelistAuditSource.includes('Optional CommandWhitelist') || !commandWhitelistAuditSource.includes('azzamcore')) {
  throw new Error('The optional CommandWhitelist integration audit source is missing or no longer checks the AzzamCore root command.');
}
if ((pluginManifest.match(/^  azzamcore\.seen:/gm) || []).length !== 1) throw new Error('plugin.yml must declare azzamcore.seen exactly once.');
// Enforce MYTHIC+ unlimited homes and the corrected 80-to-750 Gems rank ladder.
for (const group of ['mythic','youtuber','helper','mod','admin','dev','co-owner','owner']) {
  const block = rankDefinitions.split(new RegExp(`^  ${group}:\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!/home-limit:\s*-1/.test(block)) throw new Error(`${group} must have unlimited homes.`);
}
for (const [rank, price] of Object.entries({vip:80, vipplus:140, mvp:225, mvpplus:350, elite:525, mythic:750})) {
  const block = rankDefinitions.split(new RegExp(`^  ${rank}:\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!block.includes(`price-gems: ${price}`)) throw new Error(`${rank} must cost ${price} Gems.`);
}
// /playtime is public, while VIP's premium replacement is personal time/weather control.
if (!pluginSource.includes('register("playtime", "View your accumulated survival playtime.", null)') || pluginManifest.includes('azzamcore.playtime:')) throw new Error('/playtime must be available to all players without a premium permission.');
// EssentialsX cash sources are reduced and no premium double/triple sell multiplier is defined.
if (!essentialsConfig.includes('starting-balance: 0') || !essentialsConfig.includes('sell-multipliers:\n  default: 1.0') || essentialsConfig.includes('  double: 2.0') || essentialsConfig.includes('  triple: 3.0')) throw new Error('EssentialsX starting cash/sell multiplier balance is incorrect.');
// All Vault-originated server income must be reduced before being split between cash and bank.
if (!configSource.includes('initial-percent: 93.0') || !configSource.includes('daily-min-percent: 93.0') || !configSource.includes('daily-max-percent: 95.0') || !configSource.includes('initial-sell-adjustment-percent: 130.0') || !configSource.includes('daily-sell-min-adjustment-percent: 128.0') || !configSource.includes('daily-sell-max-adjustment-percent: 132.0')) throw new Error('Shop buy and sell rates must be separately balanced from their original prices.');
if (!configSource.includes('server-income-multiplier: 0.85') || !cashRouterSource.includes('CashBankMath.applyIncomeMultiplier(amount, incomeMultiplier)')) throw new Error('The global 15% server-income reduction is not wired into the Vault deposit route.');
// Premium kit rewards use the routed AzzamCore payout subcommand so the 85% income haircut and bank overflow apply.
for (const [rank, cash] of Object.entries({vip:1200,vipplus:1500,mvp:1800,mvpplus:2100,elite:2400,mythic:3000})) {
  const block = essentialsKits.split(new RegExp(`^  ${rank}:\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!block.includes(`/azzamcore kitpayout {PLAYER} ${rank}`) || !configSource.includes(`    ${rank}: ${cash}`)) throw new Error(`${rank} kit must use its routed configured cash payout (${cash} gross).`);
}
// Direct Essentials eco setters are disabled; console /eco give is intercepted and routed via VaultCashRouter.
if (!essentialsConfig.includes('disabled-commands:') || !/^\s*- eco\s*$/m.test(essentialsConfig)
    || !pluginSource.includes('onConsoleEcoGive(ServerCommandEvent event)')
    || !pluginSource.includes('onPlayerEcoGive(PlayerCommandPreprocessEvent event)')
    || !pluginSource.includes('handleControlledEcoGive')) throw new Error('Direct /eco give must not bypass the routed income and bank policy.');
// Reject namespaced player /eco aliases and route only console give; set/reset/take are not allowed to bypass the ledger.
if (!pluginSource.includes('parseEcoCommand(event.getMessage())')
    || !pluginSource.includes('parseEcoCommand(event.getCommand())')
    || !pluginSource.includes('case "kitpayout" -> handleKitPayout')
    || !pluginSource.includes('case "eco-give" -> handleControlledEcoGive')) throw new Error('Direct Essentials economy commands and routed staff payouts must be fully guarded.');
// Verify kit and console grants are routed through real dispatch branches, not only helper methods.
if (!pluginSource.includes('case "kitpayout" -> handleKitPayout(sender, Arrays.copyOfRange(args, 1, args.length))')
    || !pluginSource.includes('case "eco-give" -> handleControlledEcoGive(sender, Arrays.copyOfRange(args, 1, args.length))')) throw new Error('Routed console payout commands must be reachable through /azzamcore dispatch.');
if (!jobsGuide.includes('Jobs Reborn 5.2.6.7') || !jobsGuide.includes('CMILib') || !jobsGuide.includes('MONEY: -85.0')) throw new Error('Jobs Reborn 5.2.6.7 install, dependency, and income-balancing notes are required.');
// Verify optional Jobs level perks, the public five-minute tip scheduler, and region-safe FAWE guidance.
const jobsPerkSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'jobs', 'JobsPerkService.java'), 'utf8');
const tipsConfig = configSource.includes('tips:\n  enabled: true\n  interval-seconds: 300');
const npcSpawnSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'npc', 'NpcSpawnLocation.java'), 'utf8');
if (!jobsPerkSource.includes('JobsLevelUpEvent') || !jobsPerkSource.includes('level-up perks enabled') || !jobsPerkSource.includes('saveNow()')) throw new Error('Jobs Reborn level-perk bridge must be optional and persist its tier ledger.');
if (!tipsConfig || !tipsSource.includes('intervalSeconds') || !tipsSource.includes('ClickEvent.runCommand')) throw new Error('Public clickable tips must default to a five-minute cadence.');
if (!npcSpawnSource.includes('WorldBorder') || !npcSpawnSource.includes('feet.isPassable()') || !bankNpcSource.includes('spawn(location, Villager.class') || !questNpcSource.includes('spawn(location, Villager.class')) throw new Error('NPC placement must select a safe grounded location and tag entities in the spawn callback.');
// Failed NPC placement must keep its diagnostic message instead of appending a false generic usage hint.
const npcAdminHandler = pluginSource.slice(pluginSource.indexOf('private void handleNpcAdmin('), pluginSource.indexOf('private void handleDangerZoneAdmin('));
if (!npcAdminHandler.includes('else bankNpcs.spawn(player, name);') || !npcAdminHandler.includes('else quests.placeNpc(player, kind);')
    || !npcAdminHandler.includes('retain the placement service\'s safe-location, storage, and spawn-cleanup diagnostics on failure.')) throw new Error('NPC spawn command must preserve detailed placement failure diagnostics.');
// Use the repository-owned FAWE policy note fixture so build.js has no docs-directory dependency.
const faweGuide = readAuditFixture('build-audit', 'docs', 'FAWE-REPLACENEAR.md');
// Validate the FAWE merge contract from an embedded snippet fixture rather than a sibling manual-merge folder.
const faweConfigFragment = readAuditFixture('build-audit', 'manual-merge', 'FastAsyncWorldEdit', 'config.yml.fragment');
const defaultRankBlock = rankDefinitions.split(/^  default:\n/m)[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
const adminRankBlock = rankDefinitions.split(/^  admin:\n/m)[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
const fawePermissions = ['worldedit.replacenear', 'fawe.worldguard', 'fawe.worldguard.member'];
if (fawePermissions.some(permission => defaultRankBlock.includes(`- ${permission}`))
    || fawePermissions.some(permission => !adminRankBlock.includes(`- ${permission}`))
    || ['fawe.admin', 'fawe.bypass', 'fawe.bypass.regions', 'worldguard.region.bypass'].some(permission => adminRankBlock.includes(`- ${permission}`))) {
  throw new Error('Build 12 must keep FAWE replacenear/WorldGuard permissions on ADMIN only and must not grant a global bypass.');
}
if (!faweConfigFragment.includes('region-restrictions: true')
    || !faweConfigFragment.includes('allow-blacklists: true')
    || !faweConfigFragment.includes('worldguard-region-blacklist: true')
    || !faweGuide.includes('21 × 21 × 21') || !faweGuide.includes('minecraft:grass_block')
    || !faweGuide.includes('unclaimed wilderness')) {
  throw new Error('Build 12 FAWE policy must permit wilderness editing via WorldGuard blacklist mode while preserving protected regions and exact block diagnostics.');
}
if (!pluginSource.includes('sender.isOp()') || !pluginSource.includes('return isConsole(sender) || sender.isOp() || sender.hasPermission(permission)')) throw new Error('Every registered AzzamCore command and nested permission gate must honor Bukkit OP status.');

// The menu confirmation is the only Java source call site allowed to buy a rank with Gems.
if (pluginSource.includes('rankUpgradeService.purchase(') || !menuSource.includes('rankUpgradeService.purchase(player, rankId, points)') || !menuSource.includes('for (String benefit : rank.benefits()) lore.add')) throw new Error('Rank purchases must be GUI-only and show full benefit lore.');

if (!configSource.includes('server-income-multiplier: 0.85')
    || !configSource.includes('x: 0.0') || !configSource.includes('y: 72.0') || !configSource.includes('z: 0.0')) {
  throw new Error('Build 11 money-income and exact spawn defaults are incomplete.');
}

if (configSource.includes('%rate%%%') || configSource.includes('%sell_adjustment%%%')) throw new Error('Build 11 shop-rate messages contain a duplicated percent marker.');
if (pluginSource.includes('<dark_gray>[<aqua>AZZAM<dark_gray>]') || pluginSource.includes('[AZZAM]')) throw new Error('Legacy AZZAM in-game message prefix is still present.');
// All message-domain brackets must stay white, with no generic [SERVER] identity or gray bracket regressions.
if (configSource.includes('prefix: "<gray>[<white>SERVER<gray>] <reset>"')) throw new Error('Generic [SERVER] prefix must be removed; public responses use dedicated action identities.');
for (const identity of ['AzzamCore','AzzamSecurity','AzzamInfo','AzzamEconomy','AzzamShop','AzzamRewards','AzzamVoucher','AzzamRanks']) {
  if (!configSource.includes(`<white>[<white>${identity}<white>] <reset>`)) throw new Error(`${identity} message brackets must be white.`);
}
if (/<gray>\[<white>Azzam/.test(configSource)) throw new Error('AzzamCore message prefix brackets must not be gray.');
if (!menuSource.includes('Estimated total:') || !menuSource.includes('EXCHANGE_CONFIRM_SLOT = 31') || !menuSource.includes('QUANTITY_SLOT = 22')) throw new Error('Gems exchange confirmation must contain the estimate and sit directly below the emerald.');
// Reject interactive MiniMessage tags in config-backed text and keep all custom chat on the shared parser.
if (!miniMessageTextSource.includes('MiniMessage.builder().tags(FORMAT_TAGS).build()')
    || !miniMessageTextSource.includes('StandardTags.color()')
    || !miniMessageTextSource.includes('StandardTags.decorations()')
    // Ensure common <br> inputs are normalized to MiniMessage's supported newline tag.
    || !miniMessageTextSource.includes('HTML_BREAK.matcher(toMiniMessage(input)).replaceAll("<newline>")')
    || miniMessageTextSource.includes('StandardTags.clickEvent()')
    || miniMessageTextSource.includes('StandardTags.hoverEvent()')) {
  throw new Error('Player-facing configured MiniMessage must allow visual formatting only, not click/hover actions.');
}
const helpBlock = pluginSource.split('private void sendCoreHelp(CommandSender sender)')[1]?.split('private void addHelpLine')[0] || '';
if (!helpBlock || /(?:^|[\"\s])\/(?:bank|achievements)\b/i.test(helpBlock) || !helpBlock.toLowerCase().includes('its available actions and required arguments are shown after you enter it') || helpBlock.includes('/azzamcore bank info <')) throw new Error('/azzamcore help must show subcommands only, without argument placeholders.');
// /shop is a help/usage command conflict, not an AzzamCore menu registration; keep diagnosis read-only.
if (!pluginSource.includes('diagnoseShopCommandOwnership')
    || !pluginSource.includes('DeluxeMenus menu config appears to claim /shop')
    || !pluginSource.includes('commands.shop') || !pluginSource.includes('shop-commands')
    || !pluginSource.includes('aliases.shop')
    || pluginSource.includes('register("shop"')) throw new Error('The /shop ownership diagnostic is missing or AzzamCore unexpectedly claims /shop.');
// Retain the public permission nodes that may be explicitly denied for controlled role-play/trolling scenarios.
if (!pluginManifest.includes('azzamcore.exchange.use:') || !pluginManifest.includes('azzamcore.voucher.redeem:'))
  throw new Error('The exchange/redeem permission nodes must remain declared.');
const registrations = [...pluginSource.matchAll(/register\("([^"]+)"/g)].map(match => match[1]);
if (!registrations.includes('vault') || !registrations.includes('dropcash')) throw new Error('The premium /vault and /dropcash commands must be registered.');
// Keep the economy-package import explicit; this prevents the missing VaultMenuService type regression.
if (!pluginSource.includes('import azzam.core.economy.VaultMenuService;')
    || !fs.existsSync(path.join(projectRoot, 'src', 'main', 'economy', 'VaultMenuService.java'))) {
  throw new Error('VaultMenuService source/import is missing from the plugin entry point.');
}
// Ensure a new player receives zero initial cash and the starter kit does not silently re-grant currency.
const starterKitBlock = essentialsKits.split(/^  starter:\s*$/m)[1]?.split(/^  [a-z][a-z0-9-]*:\s*$/m)[0] || '';
if (!essentialsConfig.includes('starting-balance: 0') || !starterKitBlock || /\/eco\s+give/i.test(starterKitBlock)) {
  throw new Error('New accounts must start at Rp 0 and the starter kit must not grant cash.');
}
// Validate the expanded premium Jobs/AuctionHouse/QuickShop entitlements in every purchasable rank.
if (sourceRankDefinitions !== rankDefinitions) throw new Error('Canonical rank definitions and replacement overlay must remain byte-for-byte synchronized.');
for (const [rank, jobs, listings, shops] of [
  ['vip', 2, 6, 15], ['vipplus', 3, 9, 25], ['mvp', 4, 12, 40],
  ['mvpplus', 5, 16, 60], ['elite', 6, 22, 90], ['mythic', 8, 30, 150]
]) {
  const block = rankDefinitions.split(new RegExp(`^  ${rank}:\\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!block.includes(`jobs.max.${jobs}`) || !block.includes(`auctionhouse.rank.${rank}`)
      || !block.includes(`azzam.shoplimit.${rank}`)
      || !auctionHousePermissions.includes(`\"auctionhouse.rank.${rank}\": ${listings}`)) {
    throw new Error(`${rank} is missing its Jobs/AuctionHouse/QuickShop premium entitlements.`);
  }
  if (!block.includes(`price-gems: ${({vip:80,vipplus:140,mvp:225,mvpplus:350,elite:525,mythic:750})[rank]}`)) {
    throw new Error(`${rank} is missing its current Gems purchase price.`);
  }
}
// Read expected QuickShop-Hikari limits from the committed source-only audit fixture.
const quickShopRankMerge = readAuditFixture('build-audit', 'plugins', 'QuickShop-Hikari', 'rank-limits.merge.yml');
if (!quickShopRankMerge.includes('vip: 15') || !quickShopRankMerge.includes('mythic: 150')) {
  throw new Error('QuickShop-Hikari premium rank-limit merge is incomplete.');
}


// Guard Paper's profile/IP ban-list completion against wildcard-capture inference regressions.
const typedBanCompletionReads = [
  'Bukkit.getBanList(BanListType.PROFILE).<BanEntry<PlayerProfile>>getEntries()',
  'Bukkit.getBanList(BanListType.IP).<BanEntry<InetAddress>>getEntries()'
];
for (const expression of typedBanCompletionReads) {
  if (!pluginSource.includes(expression)) {
    throw new Error(`Ban-list argument completion must use an explicit entry type: ${expression}`);
  }
}

if (registrations.length === 0) {
  throw new Error('No AzzamCore BasicCommand registrations were found.');
}
if (new Set(registrations).size !== registrations.length) {
  throw new Error('Duplicate AzzamCore command registrations were found.');
}

const executeStart = pluginSource.indexOf('public void execute(CommandSourceStack source');
const suggestStart = pluginSource.indexOf('public Collection<String> suggest(CommandSourceStack source', executeStart);
if (executeStart < 0 || suggestStart < 0) {
  throw new Error('Could not locate the native Paper BasicCommand dispatcher.');
}
const dispatchSource = pluginSource.slice(executeStart, suggestStart);
for (const label of registrations) {
  // Verify aliases such as temp-ban are routed through a shared switch case, not silently left unhandled.
  const route = label === 'temp-ban'
    ? /case\s+"tempban"\s*,\s*"temp-ban"/.test(dispatchSource)
    : dispatchSource.includes(`case "${label}"`);
  if (!route) throw new Error(`Registered command /${label} has no BasicCommand dispatcher route.`);
  if (!completionTest.includes(`s("${label}"`)) {
    throw new Error(`Registered command /${label} has no argument-completion scenario in CommandCompletionSelfTest.`);
  }
}

const classpath = [path.join(projectRoot, 'target', 'classes'), path.join(projectRoot, 'target', 'test-classes')].join(path.delimiter);
const javaArgs = ['-cp', classpath, 'azzam.core.CommandCompletionSelfTest', pluginSourcePath];
const result = spawnSync(process.env.JAVA || 'java', javaArgs, { cwd: projectRoot, encoding: 'utf8' });
if (result.stdout) process.stdout.write(result.stdout);
if (result.stderr) process.stderr.write(result.stderr);
if (result.error) throw result.error;
if (result.status !== 0) process.exit(result.status || 1);

// Keep routine build output focused on developer-facing results rather than internal contract details.
console.log('Startup and permission checks passed.');
console.log(`Command checks passed: ${registrations.length} registered commands; ${completionScenarioCount} completion scenarios verified.`);


// The protect additive Gems store and voucher systems while keeping the original rank-shop/exchange flows intact.
const gemsShopPath = path.join(projectRoot, 'src', 'main', 'economy', 'GemsShopService.java');
const gemsShopSource = fs.readFileSync(gemsShopPath, 'utf8');
const gemsShopCatalog = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'gems-shop.yml'), 'utf8');
const voucherServiceSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'voucher', 'VoucherService.java'), 'utf8');
const voucherItemSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'voucher', 'VoucherItemService.java'), 'utf8');
if (!pluginSource.includes('new azzam.core.economy.GemsShopService')
    || !pluginSource.includes('economyMenus.configureGemsShop(gemsShop)')
    || !pluginSource.includes('case "crate-gems" -> handleCrateGems')
    || !menuSource.includes('OVERVIEW_STORE_SLOT')
    || !gemsShopSource.includes('purchaseStore.save(purchases)')
    || !gemsShopSource.includes('SAFE_TEMP_PERMISSIONS')
    || !gemsShopSource.includes('REFUND_PENDING')
    || !gemsShopSource.includes('isConfiguredCrate')
    || !gemsShopCatalog.includes('crate-keys:') || !gemsShopCatalog.includes('cosmetics:')
    || !gemsShopCatalog.includes('convenience:') || !gemsShopCatalog.includes('special-items:')
    || !gemsShopCatalog.includes('custom-vouchers:')) {
  throw new Error('Build 13 additive Gems Store categories, protected purchases, or voucher/crate integrations are missing.');
}
if (!voucherServiceSource.includes('issueCrateKey') || !voucherServiceSource.includes('issueReward')
    || !voucherServiceSource.includes('giveCatalogReward') || !voucherItemSource.includes('crate-key-voucher')
    || !voucherItemSource.includes('reward-voucher')) {
  throw new Error('Build 13 crate-key/item reward vouchers must be additive extensions of the existing voucher ledger.');
}
const rankCatalogSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'rank', 'RankCatalog.java'), 'utf8');
if (!rankCatalogSource.includes('filterLegacyDefaultPermissions')
    || !auditPolicySource.includes('legacyDefaultFaweRemediationCommands')
    || !rankCatalogSource.includes('worldedit.replacenear')
    // The verify exact stale grants are unset while wildcard-derived grants get node-specific false overrides.
    || !auditSource.includes('block/remove only the retired FAWE editing nodes')
    || !auditPolicySource.includes('lp group default permission unset ')
    || !auditPolicySource.includes('lp group default permission set ')) {
  throw new Error('Build 13 must filter stale default-rank FAWE audit requirements and use narrowly scoped LuckPerms remediation.');
}
// Validate the three Build 13 crate contracts from tracked audit fixtures without an external config overlay.
for (const crate of ['AzzamBasic.yml', 'AzzamRoyal.yml', 'AzzamMythic.yml']) {
  const crateSource = readAuditFixture('build-audit', 'plugins', 'CrazyCrates', 'crates', crate);
  // The each new crate requires exactly one key without changing CrazyCrates' global setting for existing crates.
  if (!/RequiredKeys:\s*1/.test(crateSource)) {
    throw new Error(`Build 13 crate ${crate} must use the one-key-per-opening default.`);
  }
}
console.log('Store, voucher, and FAWE compatibility checks passed.');
