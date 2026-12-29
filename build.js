#!/usr/bin/env node
'use strict';

// Changed: add a source-level command registry audit and run the same pure completion scenarios used by the PowerShell build.
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const projectRoot = __dirname;
// Changed: keep build.js self-contained by reading immutable audit fixtures committed with the AzzamCore source.
const auditFixtureRoot = path.join(projectRoot, 'src', 'test', 'resources', 'fixtures');
const readAuditFixture = (...segments) => fs.readFileSync(path.join(auditFixtureRoot, ...segments), 'utf8');
const pluginSourcePath = path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'AzzamCorePlugin.java');
const completionTestPath = path.join(projectRoot, 'src', 'test', 'java', 'id', 'azzam', 'server', 'core', 'CommandCompletionSelfTest.java');
const pluginSource = fs.readFileSync(pluginSourcePath, 'utf8');
const completionTest = fs.readFileSync(completionTestPath, 'utf8');
// Changed: protect the committed CommandWhitelist semantic fixture check used by source-only builds.
const rankBenefitsTestSource = fs.readFileSync(path.join(projectRoot, 'src', 'test', 'java', 'id', 'azzam', 'server', 'core', 'rank', 'RankBenefitsSelfTest.java'), 'utf8');
// Changed: fail fast if Build 11's transaction-rate hook, bulk limits, or public prefix are accidentally removed.
const configSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'config.yml'), 'utf8');
const menuSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'economy', 'EconomyMenuService.java'), 'utf8');
// Changed: verify the rank-shop offer filter and the debit/refund service together.
const rankUpgradeSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'rank', 'RankUpgradeService.java'), 'utf8');
const rateFiles = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'shop', 'ShopBuyPriceFileService.java'), 'utf8');
const rateTransformer = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'shop', 'ShopBuyPriceFileTransformer.java'), 'utf8');
const rateService = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'shop', 'BuyPriceRateService.java'), 'utf8');
// Changed: audit the committed LuckPerms contract fixture instead of requiring a sibling deployment overlay.
const luckPermsConfig = readAuditFixture('build-audit', 'plugins', 'LuckPerms', 'config.yml');
const auditSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'rank', 'LuckPermsRankAuditor.java'), 'utf8');
// Changed: ensure the permission classifier stays narrow and the explicitly required ADMIN access is protected.
const auditPolicySource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'rank', 'PluginPermissionAuditPolicy.java'), 'utf8');
// Changed: verify Build 11's per-rank comma-ready audit summary and inheritance de-duplication.
const rankAuditSummarySource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'rank', 'RankPermissionAuditSummary.java'), 'utf8');
// Changed: verify Build 11's private root cannot leak back into public CommandWhitelist groups or duplicate descriptor nodes.
const pluginManifest = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'plugin.yml'), 'utf8');
// Changed: use the project-owned CommandWhitelist fixture so builds do not depend on an external overlay folder.
const commandWhitelist = readAuditFixture('plugins', 'CommandWhitelist', 'config.yml');
// Changed: verify the current premium price schedule and slow-money rank fixture contract.
// Changed: compare the canonical source registry with the committed test snapshot, without reading outside the repository.
const rankDefinitions = readAuditFixture('plugins', 'AzzamCore', 'rank-definitions.yml');
// Changed: compare the canonical source registry with the committed test snapshot to stop rank prices/benefits drifting apart.
const sourceRankDefinitions = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'rank-definitions.yml'), 'utf8');
// Changed: keep the six expected AuctionHouse limits in a source-controlled audit fixture.
const auctionHousePermissions = readAuditFixture('build-audit', 'plugins', 'AuctionHouse', 'permissions.yml');
// Changed: use the checked-in EssentialsX snapshot for cash and command policy checks.
const essentialsConfig = readAuditFixture('plugins', 'Essentials', 'config.yml');
// Changed: use the checked-in EssentialsX kit snapshot for starter and premium payout checks.
const essentialsKits = readAuditFixture('plugins', 'Essentials', 'kits.yml');
// Changed: check the required Jobs integration note from a committed audit fixture, not an external docs folder.
const jobsGuide = readAuditFixture('build-audit', 'docs', 'JOBS-REBORN-5.2.6.7.md');
// Changed: inspect the actual Vault proxy source rather than looking for its implementation inside the Paper plugin entry point.
const cashRouterSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'bank', 'VaultCashRouter.java'), 'utf8');
// Changed: validate the new NPC protection, per-viewer presentation, and Bedrock-safe dialogue implementation.
const npcDialogueSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'npc', 'NpcDialogueMenuService.java'), 'utf8');
const npcPresentationSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'npc', 'NpcPresentationService.java'), 'utf8');
const bankNpcSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'bank', 'BankNpcService.java'), 'utf8');
// Changed: protect the expanded bank GUI and account-sensitive TAB scoreboard placeholder against regressions.
const bankMenuSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'bank', 'BankMenuService.java'), 'utf8');
const placeholderSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'placeholder', 'AzzamPlaceholderExpansion.java'), 'utf8');
// Changed: enforce ordinary NPC role labels while keeping each staff-facing reference distinct.
const questNpcSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'quest', 'QuestService.java'), 'utf8');
// Changed: keep the bank contract in the embedded AzzamCore configuration fixture.
const bankConfigOverlay = readAuditFixture('plugins', 'AzzamCore', 'config.yml');
// Changed: validate persisted NPC placements, admin bank operations, cash vouchers, and repeating combat/passive action bars.
const npcLocationStoreSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'npc', 'NpcLocationStore.java'), 'utf8');
const combatSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'combat', 'CombatService.java'), 'utf8');
const combatMathSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'combat', 'CombatPolicyMath.java'), 'utf8');
const bankServiceSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'bank', 'BankService.java'), 'utf8');
// Changed: guard the prior unresolved VaultBridge symbol by requiring a shared neutral money-limit utility.
const moneyLimitsSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'economy', 'MoneyLimits.java'), 'utf8');
// Changed: verify public tips, manual-claim achievements and physical voucher items are constructed and registered.
const achievementSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'achievement', 'AchievementService.java'), 'utf8');
const tipsSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'tips', 'TipsService.java'), 'utf8');
const physicalVoucherSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'voucher', 'VoucherItemService.java'), 'utf8');

// Changed: validate the Build 11 three-NPC quest architecture and separate per-line daily repeatables.
const questSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'quest', 'QuestService.java'), 'utf8');
// Changed: ensure the Java rank test uses the same checked-in CommandWhitelist fixture as this source-only audit.
if (!rankBenefitsTestSource.includes('readEmbeddedFixture("/fixtures/plugins/CommandWhitelist/config.yml")')) {
  throw new Error('RankBenefitsSelfTest must validate the committed CommandWhitelist fixture without an external overlay directory.');
}

if (!questSource.includes('placeNpc(Player staff, String lineId)')
    || !questSource.includes('new Quest("town_') || !questSource.includes('new Quest("mining_')
    || !questSource.includes('new Quest("guardian_') || !questSource.includes('new Quest("daily_guard_')
    || !questSource.includes('allLinesComplete(data, base)') || !questSource.includes('migrateLegacyProgress')) {
  throw new Error('The three dedicated NPC questlines, repeatable tasks, grand reward and legacy progress migration must be present.');
}
// Changed: require all new NPC presentation safeguards and the unique staff-facing references.
if (!npcDialogueSource.includes('Material.LIME_DYE') || !npcDialogueSource.includes('finalButtonLabel')
    || !bankNpcSource.includes('LegacyComponentSerializer.legacyAmpersand()')
    || !questSource.includes('LegacyComponentSerializer.legacySection()')
    || !npcPresentationSource.includes('onNpcDamage(EntityDamageEvent event)')
    || !npcPresentationSource.includes('onNpcCombust(EntityCombustEvent event)')
    || !npcPresentationSource.includes('ENTITY_HEAD_ROTATION')
    || !bankNpcSource.includes('Account requirements')
    || !questSource.includes('npcReference(normalized)')
    || !pluginManifest.includes('  - ProtocolLib')) {
  throw new Error('NPCs must be protected, use inventory dialogue with Continue, and retain optional per-viewer head tracking.');
}
// Changed: ensure NPC positions are durable, left-click accessible, and bank-only Banker dialogue never opens quest content.
if (!pluginSource.includes('resolve("npc.yml")')
    || !npcLocationStoreSource.includes('world-uuid') || !npcLocationStoreSource.includes('clearMany(')
    || !bankNpcSource.includes('PrePlayerAttackEntityEvent') || !questSource.includes('PrePlayerAttackEntityEvent')
    || bankNpcSource.includes('quests.open(') || !bankNpcSource.includes('Manage my bank account')) {
  throw new Error('NPC placement persistence, left-click interaction, or bank-only Banker scope is incomplete.');
}
// Changed: admin bank and /dropcash must use the durable ledger/voucher services and remain separately permissioned.
// Changed: keep all player-facing progression and delivery features wired into the live plugin lifecycle.
if (!pluginSource.includes('new AchievementService(') || !pluginSource.includes('new TipsService(this)')
    || !pluginSource.includes('new VoucherItemService(') || !pluginSource.includes('registerEvents(voucherItems, this)')
    || !pluginSource.includes('action.equals("give")') || !physicalVoucherSource.includes('addEnchant(Enchantment.UNBREAKING, 1, true)')
    || !achievementSource.includes('TARGETS = {50, 100, 250, 500, 1000}')
    || !achievementSource.includes('migrateLegacyClaimIds') || !achievementSource.includes('public void onPerkCombatDamage')
    || !tipsSource.includes('300L') || !tipsSource.includes('ClickEvent.runCommand')) {
  throw new Error('Achievements, clickable five-minute tips, achievement perks, or physical voucher delivery are incomplete.');
}
// Changed: rank shop is deliberately compact and keeps all six eligible offer slots inside a 27-slot inventory.
if (!menuSource.includes('createMenuSized(MenuType.RANK_SHOP, 27')
    || !menuSource.includes('RANK_SHOP_CLOSE_SLOT') || !menuSource.includes('RANK_SHOP_BACK_SLOT')) {
  throw new Error('The compact 27-slot rank shop layout is required.');
}
if (!pluginSource.includes('register("dropcash"') || !pluginSource.includes('handleDropCash(CommandSender sender, String[] args)')
    || !pluginSource.includes('handleAdminBank(CommandSender sender, String[] args)')
    || !pluginSource.includes('resolveBankTargets(String selector)')
    || !pluginManifest.includes('azzamcore.bank.manage') || !sourceRankDefinitions.includes('azzamcore.bank.manage')
    || !bankServiceSource.includes('adminDeleteAccount(UUID playerId)')
    || !combatSource.includes('meta.addEnchant(Enchantment.UNBREAKING, 1, true)')) {
  throw new Error('Cash-voucher or DEV bank administration changes are incomplete.');
}
// Changed: check that combat lasts 45 seconds, re-sends active bars, and scales death cash above Rp 5.000.
if (!configSource.includes('tag-seconds: 45') || !configSource.includes('death-cash-drop-scale-threshold: 5000')
    || !configSource.includes('death-cash-drop-scale-percent: 10.0')
    || !combatSource.includes('runTaskTimer(plugin, this::refreshActionBars, 1L, 10L)')
    || !combatMathSource.includes('deathCashDropCeiling')) {
  throw new Error('Combat duration, repeating action-bar, or scaled death-cash requirements are missing.');
}
if (bankServiceSource.includes('VaultBridge') || !bankServiceSource.includes('MoneyLimits.MAX_EXACT_INTEGER_AMOUNT')
    || !moneyLimitsSource.includes('MAX_EXACT_INTEGER_AMOUNT = 9_007_199_254_740_991L')) {
  throw new Error('BankService must use the shared exact-integer money limit without a VaultBridge dependency.');
}
// Changed: require the requested physical voucher give command to be routed, documented and backed by the delivery service.
if (!pluginSource.includes('case "voucher" -> handleVoucher')
    || !pluginSource.includes('if (action.equals("give"))')
    // Build 13: the source contract includes both legacy and new catalog-bound physical voucher kinds.
    || !pluginSource.includes('/azzamcore voucher give <player|*|**> <cash-voucher|gems-voucher|rank-voucher|crate-key-voucher|reward-voucher> <value>')
    || !pluginSource.includes('voucherItems.give(target, kind, value, sender.getName())')) {
  throw new Error('/azzamcore voucher give must be registered, documented and deliver a physical voucher item.');
}
if (!pluginSource.includes('town-steward|prospector|guard')
    || !pluginSource.includes('banker|town-steward|prospector|guard|all')) {
  throw new Error('Staff-facing NPC commands must expose the unique NPC references.');
}
// Changed: keep in-world labels conventional and ensure the AzzamCore source config matches its install overlay.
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
  [rateService, 'save(today, initialBuy, initialSell, "initial-default")', 'initial persisted rate uses configured buy/sell defaults'],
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
// Changed: the audit must emit grouped, copy-ready rank permissions and summarize parent inheritance rather than repeating every grant.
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
// Changed: ensure /repair shares the persistent cooldown policy and only MOD+ ranks receive the narrow EssentialsX bypasses.
if (!essentialsConfig.includes('repair: 600')
    || !sourceRankDefinitions.includes('essentials.commandcooldowns.bypass.feed')
    || !sourceRankDefinitions.includes('essentials.commandcooldowns.bypass.heal')
    || !sourceRankDefinitions.includes('essentials.commandcooldowns.bypass.repair')) {
  throw new Error('Build 11 /repair and MOD+ cooldown-bypass requirements are incomplete.');
}
// Changed: protect the requested bank transfer overview and the red N/A/green-balance scoreboard state.
if (!bankMenuSource.includes('Bank Transfer') || !bankMenuSource.includes('accountCreatedAt')
    || !bankMenuSource.includes('/bank transfer ')
    || !placeholderSource.includes('case "bank_scoreboard"')
    || !placeholderSource.includes('&c[N/A]')
    || !placeholderSource.includes('bank.hasAccount(player.getUniqueId())') || !placeholderSource.includes('? "&a" +')) {
  throw new Error('Build 11 bank GUI transfer/information or account-sensitive scoreboard formatting is incomplete.');
}
// Changed: ensure public achievements and the colored clickable administrator help are registered and executable.
if (!pluginSource.includes('register("achievements"')
    || !pluginSource.includes('case "achievements" -> handleAchievements')
    || !pluginSource.includes('ClickEvent.suggestCommand(command)')
    || !tipsSource.includes('new Tip("Passive mode"')) {
  throw new Error('Build 11 achievements/help/tips command wiring is incomplete.');
}

for (const [source, marker, label] of mustContain) if (!source.includes(marker)) throw new Error(`Build 11 contract missing: ${label}`);
if (!luckPermsConfig.includes('apply-wildcards: true') || !luckPermsConfig.includes('apply-default-negated-permissions-before-wildcards: false')) throw new Error('LuckPerms DEV wildcard configuration must be true/false respectively.');
// Changed: the private root is limited to DEV and its two trusted ownership descendants in CommandWhitelist.
// Changed: split the groups section by top-level group headers so nested subcommands cannot confuse the allow-list audit.
const groupsStart = commandWhitelist.indexOf('\ngroups:');
if (groupsStart < 0) throw new Error('CommandWhitelist groups section is missing.');
const groupsText = commandWhitelist.slice(groupsStart);
const groupHeaders = [...groupsText.matchAll(/^  ([a-z0-9_-]+):\s*$/gm)];
const rootCommandGroups = groupHeaders.filter((match, index) => {
  const start = match.index + match[0].length;
  const end = index + 1 < groupHeaders.length ? groupHeaders[index + 1].index : groupsText.length;
  return /^\s+- azzamcore\s*$/m.test(groupsText.slice(start, end));
}).map(match => match[1]);
if (JSON.stringify([...rootCommandGroups].sort()) !== JSON.stringify(['co-owner', 'dev', 'owner'])) throw new Error(`/azzamcore must be allow-listed only for DEV and its ownership descendants; found: ${rootCommandGroups.join(', ') || 'none'}.`);
// Changed: the CommandWhitelist plugin uses explicit per-group lists; ownership groups mirror every DEV root and subcommand.
const readGroupBlock = (name) => {
  const matches = [...groupsText.matchAll(/^  ([a-z0-9_-]+):\s*$/gm)];
  const index = matches.findIndex((item) => item[1] === name);
  if (index < 0) throw new Error(`CommandWhitelist group ${name} is missing.`);
  const start = matches[index].index + matches[index][0].length;
  const end = index + 1 < matches.length ? matches[index + 1].index : groupsText.length;
  return groupsText.slice(start, end);
};
const devBlock = readGroupBlock('dev');
// Changed: keep the complete MOD moderation and unrestricted-flight command set in the canonical CommandWhitelist fixture.
const modBlock = readGroupBlock('mod');
for (const command of ['fly', 'mute', 'unmute', 'kick', 'tempban', 'temp-ban', 'warn', 'warnings', 'clearwarnings', 'unwarn', 'freeze', 'unfreeze', 'clearchat']) {
  const escapedCommand = command.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  if (!new RegExp(`^\\s+- ${escapedCommand}\\s*$`, 'm').test(modBlock)) {
    throw new Error(`MOD is missing CommandWhitelist command /${command}.`);
  }
}
for (const ownerGroup of ['co-owner', 'owner']) {
  const block = readGroupBlock(ownerGroup);
  for (const root of ['azzamcore', 'lp', 'tab', 'papi', 'grim', 'worldedit', 'fawe', 'chunky', 'coreprotect', 'ah', 'qs']) {
    if (!new RegExp(`^\\s+- ${root}\\s*$`, 'm').test(block)) throw new Error(`${ownerGroup} is missing DEV command /${root} in CommandWhitelist.`);
  }
  for (const subcommand of ['grim alerts', 'lp editor', 'lp verbose', 'tab reload', 'papi ecloud', 'essentials reload']) {
    if (!new RegExp(`^\\s+- ${subcommand.replace(/[.*+?^${}()|[\\]\\]/g, '\\$&')}\\s*$`, 'm').test(block)) throw new Error(`${ownerGroup} is missing DEV subcommand ${subcommand}.`);
  }
}
if ((pluginManifest.match(/^  azzamcore\.seen:/gm) || []).length !== 1) throw new Error('plugin.yml must declare azzamcore.seen exactly once.');
// Changed: enforce MYTHIC+ unlimited homes and the corrected 80-to-750 Gems rank ladder.
for (const group of ['mythic','youtuber','helper','mod','admin','dev','co-owner','owner']) {
  const block = rankDefinitions.split(new RegExp(`^  ${group}:\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!/home-limit:\s*-1/.test(block)) throw new Error(`${group} must have unlimited homes.`);
}
for (const [rank, price] of Object.entries({vip:80, vipplus:140, mvp:225, mvpplus:350, elite:525, mythic:750})) {
  const block = rankDefinitions.split(new RegExp(`^  ${rank}:\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!block.includes(`price-gems: ${price}`)) throw new Error(`${rank} must cost ${price} Gems.`);
}
// Changed: /playtime is public, while VIP's premium replacement is personal time/weather control.
if (!pluginSource.includes('register("playtime", "View your accumulated survival playtime.", null)') || pluginManifest.includes('azzamcore.playtime:') || !commandWhitelist.includes('    - playtime')) throw new Error('/playtime must be available to all players without a premium permission.');
// Changed: EssentialsX cash sources are reduced and no premium double/triple sell multiplier is defined.
if (!essentialsConfig.includes('starting-balance: 0') || !essentialsConfig.includes('sell-multipliers:\n  default: 1.0') || essentialsConfig.includes('  double: 2.0') || essentialsConfig.includes('  triple: 3.0')) throw new Error('EssentialsX starting cash/sell multiplier balance is incorrect.');
// Changed: all Vault-originated server income must be reduced before being split between cash and bank.
if (!configSource.includes('initial-percent: 93.0') || !configSource.includes('daily-min-percent: 93.0') || !configSource.includes('daily-max-percent: 95.0') || !configSource.includes('initial-sell-adjustment-percent: 130.0') || !configSource.includes('daily-sell-min-adjustment-percent: 128.0') || !configSource.includes('daily-sell-max-adjustment-percent: 132.0')) throw new Error('Shop buy and sell rates must be separately balanced from their original prices.');
if (!configSource.includes('server-income-multiplier: 0.85') || !cashRouterSource.includes('CashBankMath.applyIncomeMultiplier(amount, incomeMultiplier)')) throw new Error('The global 15% server-income reduction is not wired into the Vault deposit route.');
// Changed: premium kit rewards use the routed AzzamCore payout subcommand so the 85% income haircut and bank overflow apply.
for (const [rank, cash] of Object.entries({vip:1200,vipplus:1500,mvp:1800,mvpplus:2100,elite:2400,mythic:3000})) {
  const block = essentialsKits.split(new RegExp(`^  ${rank}:\n`, 'm'))[1]?.split(/^  [a-z][a-z0-9-]*:\n/m)[0] || '';
  if (!block.includes(`/azzamcore kitpayout {PLAYER} ${rank}`) || !configSource.includes(`    ${rank}: ${cash}`)) throw new Error(`${rank} kit must use its routed configured cash payout (${cash} gross).`);
}
// Changed: direct Essentials eco setters are disabled; console /eco give is intercepted and routed via VaultCashRouter.
if (!essentialsConfig.includes('disabled-commands:') || !/^\s*- eco\s*$/m.test(essentialsConfig)
    || !pluginSource.includes('onConsoleEcoGive(ServerCommandEvent event)')
    || !pluginSource.includes('onPlayerEcoGive(PlayerCommandPreprocessEvent event)')
    || !pluginSource.includes('handleControlledEcoGive')) throw new Error('Direct /eco give must not bypass the routed income and bank policy.');
// Changed: reject namespaced player /eco aliases and route only console give; set/reset/take are not allowed to bypass the ledger.
if (!pluginSource.includes('parseEcoCommand(event.getMessage())')
    || !pluginSource.includes('parseEcoCommand(event.getCommand())')
    || !pluginSource.includes('case "kitpayout" -> handleKitPayout')
    || !pluginSource.includes('case "eco-give" -> handleControlledEcoGive')) throw new Error('Direct Essentials economy commands and routed staff payouts must be fully guarded.');
// Changed: verify kit and console grants are routed through real dispatch branches, not only helper methods.
if (!pluginSource.includes('case "kitpayout" -> handleKitPayout(sender, Arrays.copyOfRange(args, 1, args.length))')
    || !pluginSource.includes('case "eco-give" -> handleControlledEcoGive(sender, Arrays.copyOfRange(args, 1, args.length))')) throw new Error('Routed console payout commands must be reachable through /azzamcore dispatch.');
if (!jobsGuide.includes('Jobs Reborn 5.2.6.7') || !jobsGuide.includes('CMILib') || !jobsGuide.includes('MONEY: -85.0')) throw new Error('Jobs Reborn 5.2.6.7 install, dependency, and income-balancing notes are required.');
// Changed: verify optional Jobs level perks, the public five-minute tip scheduler, and region-safe FAWE guidance.
const jobsPerkSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'jobs', 'JobsPerkService.java'), 'utf8');
const tipsConfig = configSource.includes('tips:\n  enabled: true\n  interval-seconds: 300');
const npcSpawnSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'npc', 'NpcSpawnLocation.java'), 'utf8');
if (!jobsPerkSource.includes('JobsLevelUpEvent') || !jobsPerkSource.includes('level-up perks enabled') || !jobsPerkSource.includes('saveNow()')) throw new Error('Jobs Reborn level-perk bridge must be optional and persist its tier ledger.');
if (!tipsConfig || !tipsSource.includes('intervalSeconds') || !tipsSource.includes('ClickEvent.runCommand')) throw new Error('Public clickable tips must default to a five-minute cadence.');
if (!npcSpawnSource.includes('WorldBorder') || !npcSpawnSource.includes('feet.isPassable()') || !bankNpcSource.includes('spawn(location, Villager.class') || !questNpcSource.includes('spawn(location, Villager.class')) throw new Error('NPC placement must select a safe grounded location and tag entities in the spawn callback.');
// Changed: failed NPC placement must keep its diagnostic message instead of appending a false generic usage hint.
const npcAdminHandler = pluginSource.slice(pluginSource.indexOf('private void handleNpcAdmin('), pluginSource.indexOf('private void handleDangerZoneAdmin('));
if (!npcAdminHandler.includes('else bankNpcs.spawn(player, name);') || !npcAdminHandler.includes('else quests.placeNpc(player, kind);')
    || !npcAdminHandler.includes('retain the placement service\'s safe-location, storage, and spawn-cleanup diagnostics on failure.')) throw new Error('NPC spawn command must preserve detailed placement failure diagnostics.');
// Changed: use the repository-owned FAWE policy note fixture so build.js has no docs-directory dependency.
const faweGuide = readAuditFixture('build-audit', 'docs', 'FAWE-REPLACENEAR.md');
// Changed: validate the FAWE merge contract from an embedded snippet fixture rather than a sibling manual-merge folder.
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

// Changed: the menu confirmation is the only Java source call site allowed to buy a rank with Gems.
if (pluginSource.includes('rankUpgradeService.purchase(') || !menuSource.includes('rankUpgradeService.purchase(player, rankId, points)') || !menuSource.includes('for (String benefit : rank.benefits()) lore.add')) throw new Error('Rank purchases must be GUI-only and show full benefit lore.');

if (!configSource.includes('server-income-multiplier: 0.85')
    || !configSource.includes('x: 0.0') || !configSource.includes('y: 72.0') || !configSource.includes('z: 0.0')) {
  throw new Error('Build 11 money-income and exact spawn defaults are incomplete.');
}

if (configSource.includes('%rate%%%') || configSource.includes('%sell_adjustment%%%')) throw new Error('Build 11 shop-rate messages contain a duplicated percent marker.');
if (pluginSource.includes('&8[&bAZZAM&8]') || pluginSource.includes('[AZZAM]')) throw new Error('Legacy AZZAM in-game message prefix is still present.');
// Changed: all message-domain brackets must stay white, with no generic [SERVER] identity or gray bracket regressions.
if (configSource.includes('prefix: "&7[&fSERVER&7] &r"')) throw new Error('Generic [SERVER] prefix must be removed; public responses use dedicated action identities.');
for (const identity of ['AzzamCore','AzzamSecurity','AzzamInfo','AzzamEconomy','AzzamShop','AzzamRewards','AzzamVoucher','AzzamRanks']) {
  if (!configSource.includes(`&f[&f${identity}&f] &r`)) throw new Error(`${identity} message brackets must be white.`);
}
if (/&7\[&fAzzam/.test(configSource)) throw new Error('AzzamCore message prefix brackets must not be gray.');
if (!menuSource.includes('Estimated total:') || !menuSource.includes('EXCHANGE_CONFIRM_SLOT = 31') || !menuSource.includes('QUANTITY_SLOT = 22')) throw new Error('Gems exchange confirmation must contain the estimate and sit directly below the emerald.');
const registrations = [...pluginSource.matchAll(/register\("([^"]+)"/g)].map(match => match[1]);
if (!registrations.includes('vault') || !registrations.includes('dropcash')) throw new Error('The premium /vault and /dropcash commands must be registered.');
// Changed: keep the economy-package import explicit; this prevents the missing VaultMenuService type regression.
if (!pluginSource.includes('import id.azzam.server.core.economy.VaultMenuService;')
    || !fs.existsSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'economy', 'VaultMenuService.java'))) {
  throw new Error('VaultMenuService source/import is missing from the plugin entry point.');
}
// Changed: ensure a new player receives zero initial cash and the starter kit does not silently re-grant currency.
const starterKitBlock = essentialsKits.split(/^  starter:\s*$/m)[1]?.split(/^  [a-z][a-z0-9-]*:\s*$/m)[0] || '';
if (!essentialsConfig.includes('starting-balance: 0') || !starterKitBlock || /\/eco\s+give/i.test(starterKitBlock)) {
  throw new Error('New accounts must start at Rp 0 and the starter kit must not grant cash.');
}
// Changed: validate the expanded premium Jobs/AuctionHouse/QuickShop entitlements in every purchasable rank.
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
// Changed: read expected QuickShop-Hikari limits from the committed source-only audit fixture.
const quickShopRankMerge = readAuditFixture('build-audit', 'plugins', 'QuickShop-Hikari', 'rank-limits.merge.yml');
if (!quickShopRankMerge.includes('vip: 15') || !quickShopRankMerge.includes('mythic: 150')) {
  throw new Error('QuickShop-Hikari premium rank-limit merge is incomplete.');
}


// Changed: guard Paper's profile/IP ban-list completion against wildcard-capture inference regressions.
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
  // Changed: verify aliases such as temp-ban are routed through a shared switch case, not silently left unhandled.
  const route = label === 'temp-ban'
    ? /case\s+"tempban"\s*,\s*"temp-ban"/.test(dispatchSource)
    : dispatchSource.includes(`case "${label}"`);
  if (!route) throw new Error(`Registered command /${label} has no BasicCommand dispatcher route.`);
  if (!completionTest.includes(`s("${label}"`)) {
    throw new Error(`Registered command /${label} has no argument-completion scenario in CommandCompletionSelfTest.`);
  }
}

const classpath = [path.join(projectRoot, 'target', 'classes'), path.join(projectRoot, 'target', 'test-classes')].join(path.delimiter);
const javaArgs = ['-cp', classpath, 'id.azzam.server.core.CommandCompletionSelfTest', pluginSourcePath];
const result = spawnSync(process.env.JAVA || 'java', javaArgs, { cwd: projectRoot, encoding: 'utf8' });
if (result.stdout) process.stdout.write(result.stdout);
if (result.stderr) process.stderr.write(result.stderr);
if (result.error) throw result.error;
if (result.status !== 0) process.exit(result.status || 1);

console.log('build.js startup-audit and command-security contracts passed: audit auto-runs from console and LuckPerms wildcard settings are true/false.');
console.log(`build.js command audit passed: ${registrations.length} registered AzzamCore commands mapped to dispatcher routes and completion scenarios.`);


// Build 13: protect additive Gems store and voucher systems while keeping the original rank-shop/exchange flows intact.
const gemsShopPath = path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'economy', 'GemsShopService.java');
const gemsShopSource = fs.readFileSync(gemsShopPath, 'utf8');
const gemsShopCatalog = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'resources', 'gems-shop.yml'), 'utf8');
const voucherServiceSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'voucher', 'VoucherService.java'), 'utf8');
const voucherItemSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'voucher', 'VoucherItemService.java'), 'utf8');
if (!pluginSource.includes('new id.azzam.server.core.economy.GemsShopService')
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
const rankCatalogSource = fs.readFileSync(path.join(projectRoot, 'src', 'main', 'java', 'id', 'azzam', 'server', 'core', 'rank', 'RankCatalog.java'), 'utf8');
if (!rankCatalogSource.includes('filterLegacyDefaultPermissions')
    || !auditPolicySource.includes('legacyDefaultFaweRemediationCommands')
    || !rankCatalogSource.includes('worldedit.replacenear')
    // Build 13: verify exact stale grants are unset while wildcard-derived grants get node-specific false overrides.
    || !auditSource.includes('block/remove only the retired FAWE editing nodes')
    || !auditPolicySource.includes('lp group default permission unset ')
    || !auditPolicySource.includes('lp group default permission set ')) {
  throw new Error('Build 13 must filter stale default-rank FAWE audit requirements and use narrowly scoped LuckPerms remediation.');
}
// Changed: validate the three Build 13 crate contracts from tracked audit fixtures without an external config overlay.
for (const crate of ['AzzamBasic.yml', 'AzzamRoyal.yml', 'AzzamMythic.yml']) {
  const crateSource = readAuditFixture('build-audit', 'plugins', 'CrazyCrates', 'crates', crate);
  // Build 13: each new crate requires exactly one key without changing CrazyCrates' global setting for existing crates.
  if (!/RequiredKeys:\s*1/.test(crateSource)) {
    throw new Error(`Build 13 crate ${crate} must use the one-key-per-opening default.`);
  }
}
console.log('Build 13 additive store, voucher and FAWE compatibility contracts passed.');
