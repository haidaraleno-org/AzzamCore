[CmdletBinding()]
param(
    # Changed: live server overlay audits are optional; ordinary source builds need no sibling replacement-files directory.
    [switch]$FullDistributionAudit
)

$ErrorActionPreference = "Stop"

# Changed: resolve the Maven project from this script's location so the script works from any current directory.
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    # Changed: require a Java 25+ toolchain because Paper 26.3 targets Java 25 bytecode.
    $versionText = (& java -version 2>&1 | Out-String)
    if ($versionText -notmatch 'version "([0-9]+)') {
        throw "Could not determine the installed Java version. Install JDK 25 or newer."
    }
    $javaMajor = [int]$Matches[1]
    if ($javaMajor -lt 25) {
        throw "JDK 25 or newer is required. Detected Java $javaMajor."
    }

    # Changed: fail with a clear instruction instead of silently skipping the Maven build.
    if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
        throw "Apache Maven 3.9+ is required and was not found on PATH."
    }
    $mavenInfo = (& mvn -version 2>&1 | Out-String)
    if ($mavenInfo -notmatch 'Apache Maven ([0-9]+)\.([0-9]+)') {
        throw "Could not determine the installed Maven version."
    }
    $mavenMajor = [int]$Matches[1]
    $mavenMinor = [int]$Matches[2]
    if (($mavenMajor -lt 3) -or (($mavenMajor -eq 3) -and ($mavenMinor -lt 9))) {
        throw "Apache Maven 3.9 or newer is required. Detected Maven $mavenMajor.$mavenMinor."
    }
    if ($mavenInfo -notmatch 'Java version: ([0-9]+)') {
        throw "Could not determine which Java runtime Maven is using."
    }
    $mavenJavaMajor = [int]$Matches[1]
    if ($mavenJavaMajor -lt 25) {
        throw "Maven is using Java $mavenJavaMajor. Set JAVA_HOME to JDK 25 or newer before building."
    }

    # Changed: build the plugin against the exact Paper 26.3 build declared in pom.xml.
    mvn -U clean package
    $mavenExitCode = $LASTEXITCODE
    if ($mavenExitCode -ne 0) {
        throw "Maven build failed with exit code $mavenExitCode. Do not install this build."
    }

    $jar = Join-Path $projectRoot "target\AzzamCore-0.1.0-alpha.1.jar"
    if (-not (Test-Path $jar)) {
        throw "Maven reported success but the expected JAR was not created: $jar"
    }
    # Changed: keep UTC/rank checks and run Rupiah formatting, voucher, benefits, and moderation regression tests.
    # Changed: add compile/provided Maven dependencies to test runtime; Bukkit YAML self-tests need Paper API classes.
    $dependencyClasspathFile = Join-Path $projectRoot "target\test-dependencies.classpath"
    mvn -q "org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath" "-DincludeScope=compile" "-Dmdep.outputFile=$dependencyClasspathFile"
    $dependencyClasspathExitCode = $LASTEXITCODE
    if ($dependencyClasspathExitCode -ne 0 -or -not (Test-Path -LiteralPath $dependencyClasspathFile)) {
        throw "Could not resolve the Maven compile/provided test classpath (exit code $dependencyClasspathExitCode). Do not install this build."
    }
    $dependencyClasspath = (Get-Content -LiteralPath $dependencyClasspathFile -Raw).Trim()
    if ([string]::IsNullOrWhiteSpace($dependencyClasspath)) {
        throw "Maven returned an empty compile/provided test classpath. Do not install this build."
    }
    $testClasspath = "target/classes;target/test-classes;$dependencyClasspath"
    java -cp $testClasspath id.azzam.server.core.UtcRateMathSelfTest
    $testExitCode = $LASTEXITCODE
    if ($testExitCode -ne 0) {
        throw "AzzamCore UTC/rate self-test failed with exit code $testExitCode. Do not install this build."
    }

    # Changed: guard against assigning Bukkit's void Location#setY mutator in NPC spawn-position calculations.
    java -cp $testClasspath id.azzam.server.core.npc.NpcSpawnLocationSourceSelfTest
    $npcSpawnSourceExitCode = $LASTEXITCODE
    if ($npcSpawnSourceExitCode -ne 0) {
        throw "AzzamCore NPC spawn-location source self-test failed with exit code $npcSpawnSourceExitCode. Do not install this build."
    }

    # Build 13: preserve the Build 12 FAWE boundary and test the legacy default-rank compatibility filter.
    java -cp $testClasspath id.azzam.server.core.rank.FawePolicySelfTest
    $fawePolicyExitCode = $LASTEXITCODE
    if ($fawePolicyExitCode -ne 0) {
        throw "AzzamCore FAWE policy self-test failed with exit code $fawePolicyExitCode. Do not install this build."
    }

    # Changed: ensure all public Rupiah messages keep Indonesian separators and exactly two decimal places.
    java -cp $testClasspath id.azzam.server.core.RupiahFormatterSelfTest
    $rupiahFormatExitCode = $LASTEXITCODE
    if ($rupiahFormatExitCode -ne 0) {
        throw "AzzamCore Rupiah-format self-test failed with exit code $rupiahFormatExitCode. Do not install this build."
    }

    # Changed: verify independent PPN purchase surcharge and PPh withholding after the existing server-income multiplier.
    java -cp $testClasspath id.azzam.server.core.tax.TaxMathSelfTest
    $taxMathExitCode = $LASTEXITCODE
    if ($taxMathExitCode -ne 0) {
        throw "AzzamCore tax-math self-test failed with exit code $taxMathExitCode. Do not install this build."
    }

    # Changed: verify the MOD+-only /fly speed scale, input bounds, and Bukkit speed conversion.
    java -cp $testClasspath id.azzam.server.core.travel.FlySpeedMathSelfTest
    $flySpeedExitCode = $LASTEXITCODE
    if ($flySpeedExitCode -ne 0) {
        throw "AzzamCore fly-speed self-test failed with exit code $flySpeedExitCode. Do not install this build."
    }

    # Changed: P0 regression test ensures only console, OP, DEV and DEV-inheriting CO-OWNER/OWNER can use /azzamcore.
    java -cp $testClasspath id.azzam.server.core.CoreCommandAccessPolicySelfTest
    $coreAccessExitCode = $LASTEXITCODE
    if ($coreAccessExitCode -ne 0) {
        throw "AzzamCore root-command access self-test failed with exit code $coreAccessExitCode. Do not install this build."
    }

    # Changed: verify the configured 93-95% daily shop buy range and base-price formula/manual validation.
    java -cp $testClasspath id.azzam.server.core.shop.BuyPriceRateMathSelfTest
    $shopRateMathExitCode = $LASTEXITCODE
    if ($shopRateMathExitCode -ne 0) {
        throw "AzzamCore shop buy-rate self-test failed with exit code $shopRateMathExitCode. Do not install this build."
    }

    # Changed: verify Build 11's thresholded, Rupiah-value-based cooldown formula without a Paper runtime.
    java -cp $testClasspath id.azzam.server.core.exchange.ExchangeCooldownMathSelfTest
    $exchangeCooldownExitCode = $LASTEXITCODE
    if ($exchangeCooldownExitCode -ne 0) {
        throw "AzzamCore exchange-cooldown self-test failed with exit code $exchangeCooldownExitCode. Do not install this build."
    }

    # Changed: only the opt-in distribution audit reads live files from the sibling replacement-files directory.
    $shopPricingDirectory = Join-Path (Split-Path -Parent $projectRoot) "replacement-files\plugins\EconomyShopGUI\shops"
    $shopPricingArguments = @()
    if ($FullDistributionAudit) {
        if (-not (Test-Path -LiteralPath $shopPricingDirectory -PathType Container)) {
            throw "Full distribution audit requested, but replacement-files\plugins\EconomyShopGUI\shops is missing."
        }

        # Changed: validate every supplied shop file, common-material sell caps, and the >=35% normal sell ratio.
        java -cp $testClasspath id.azzam.server.core.ShopPricingSelfTest $shopPricingDirectory
        $shopPricingExitCode = $LASTEXITCODE
        if ($shopPricingExitCode -ne 0) {
            throw "AzzamCore shop-pricing self-test failed with exit code $shopPricingExitCode. Do not install this build."
        }
        $shopPricingArguments = @($shopPricingDirectory)
    }
    else {
        Write-Host "Skipping live 22-file EconomyShopGUI overlay audit. Use -FullDistributionAudit with the complete server package to run it."
    }

    # Changed: always test transformer math; validate all 22 deployed shop files only when the explicit distribution switch is supplied.
    java -cp $testClasspath id.azzam.server.core.shop.ShopBuyPriceFileTransformerSelfTest @shopPricingArguments
    $shopFileRateExitCode = $LASTEXITCODE
    if ($shopFileRateExitCode -ne 0) {
        throw "AzzamCore live shop-price transformer self-test failed with exit code $shopFileRateExitCode. Do not install this build."
    }

    # Changed: verify Jobs Reborn level perks unlock only at 10/25/50/100 and never exceed 4%.
    java -cp $testClasspath id.azzam.server.core.jobs.JobsPerkMathSelfTest
    $jobsPerkExitCode = $LASTEXITCODE
    if ($jobsPerkExitCode -ne 0) {
        throw "AzzamCore Jobs perk math self-test failed with exit code $jobsPerkExitCode. Do not install this build."
    }

    java -cp $testClasspath id.azzam.server.core.rank.RankCatalogSelfTest
    $rankTestExitCode = $LASTEXITCODE
    if ($rankTestExitCode -ne 0) {
        throw "AzzamCore rank catalog self-test failed with exit code $rankTestExitCode. Do not install this build."
    }

    # Changed: verify home limits, Helper's one-hour mute-only policy, Mod kick/tempban, and benefit assignments.
    java -cp $testClasspath id.azzam.server.core.rank.RankBenefitsSelfTest
    $rankBenefitsExitCode = $LASTEXITCODE
    if ($rankBenefitsExitCode -ne 0) {
        throw "AzzamCore rank-benefits self-test failed with exit code $rankBenefitsExitCode. Do not install this build."
    }

    # Changed: verify rank-based mute authorization, strict rank-based moderation authorization and finite-expiry-only MUTED overlays.
    java -cp $testClasspath id.azzam.server.core.rank.RankMutePolicySelfTest
    $rankMuteExitCode = $LASTEXITCODE
    if ($rankMuteExitCode -ne 0) {
        throw "AzzamCore rank-mute policy self-test failed with exit code $rankMuteExitCode. Do not install this build."
    }

    # Changed: verify the global 15% income reduction, Rp1,000,000 cash cap, bank overflow and strict player transfers.
    java -cp $testClasspath id.azzam.server.core.bank.CashBankPolicySelfTest
    $cashBankExitCode = $LASTEXITCODE
    if ($cashBankExitCode -ne 0) {
        throw "AzzamCore cash/bank policy self-test failed with exit code $cashBankExitCode. Do not install this build."
    }

    # Changed: validate the Banker NPC's Rp 2,000 and two-completed-quest unlock rule without requiring a live Vault provider.
    java -cp $testClasspath id.azzam.server.core.bank.BankAccountUnlockPolicySelfTest
    $bankUnlockExitCode = $LASTEXITCODE
    if ($bankUnlockExitCode -ne 0) {
        throw "AzzamCore bank-account unlock self-test failed with exit code $bankUnlockExitCode. Do not install this build."
    }

    # Changed: verify cumulative combat-log cooldowns, capped cash notes, and exact square Danger Zone boundaries.
    java -cp $testClasspath id.azzam.server.core.combat.CombatPolicyMathSelfTest
    $combatMathExitCode = $LASTEXITCODE
    if ($combatMathExitCode -ne 0) {
        throw "AzzamCore combat-policy maths self-test failed with exit code $combatMathExitCode. Do not install this build."
    }

    java -cp $testClasspath id.azzam.server.core.voucher.VoucherExpirySelfTest
    $voucherExpiryExitCode = $LASTEXITCODE
    if ($voucherExpiryExitCode -ne 0) {
        throw "AzzamCore voucher expiry self-test failed with exit code $voucherExpiryExitCode. Do not install this build."
    }

    # Changed: run the Set-based voucher tab-completion regression test that caught build 0.0.1-3's compiler error.
    java -cp $testClasspath id.azzam.server.core.voucher.VoucherCodeSuggestionsSelfTest
    $voucherSuggestionsExitCode = $LASTEXITCODE
    if ($voucherSuggestionsExitCode -ne 0) {
        throw "AzzamCore voucher suggestion self-test failed with exit code $voucherSuggestionsExitCode. Do not install this build."
    }

    # Changed: verify the Gems menu's explicit +/-1, +/-4, +/-16, and +/-64 controls and one-million maximum clamp.
    java -cp $testClasspath id.azzam.server.core.economy.GemsQuantitySelfTest
    $gemsQuantityExitCode = $LASTEXITCODE
    if ($gemsQuantityExitCode -ne 0) {
        throw "AzzamCore Gems quantity self-test failed with exit code $gemsQuantityExitCode. Do not install this build."
    }

    # Build 13: validate live CrazyCrates reward tables against the live EconomyShopGUI sell values only for full distributions.
    if ($FullDistributionAudit) {
        java -cp $testClasspath id.azzam.server.core.economy.CrateEconomySelfTest
        $crateEconomyExitCode = $LASTEXITCODE
        if ($crateEconomyExitCode -ne 0) {
            throw "AzzamCore Build 13 crate-economy self-test failed with exit code $crateEconomyExitCode. Do not install this build."
        }
    }
    else {
        Write-Host "Skipping live CrazyCrates/EconomyShopGUI reward-economy audit; it requires the full server distribution overlays."
    }

    # Build 13: require configured crate-key voucher IDs and safe item-only reward definitions.
    java -cp $testClasspath id.azzam.server.core.voucher.VoucherRewardCatalogSelfTest
    $voucherCatalogExitCode = $LASTEXITCODE
    if ($voucherCatalogExitCode -ne 0) {
        throw "AzzamCore Build 13 voucher catalog self-test failed with exit code $voucherCatalogExitCode. Do not install this build."
    }

    # Changed: Build 11 also runs the dependency-free policy check for DEV-only plugin maintenance permissions.
    java -cp $testClasspath id.azzam.server.core.rank.PluginPermissionAuditPolicySelfTest
    $pluginAuditPolicyExitCode = $LASTEXITCODE
    if ($pluginAuditPolicyExitCode -ne 0) {
        throw "AzzamCore plugin-permission policy self-test failed with exit code $pluginAuditPolicyExitCode. Do not install this build."
    }

    # Changed: verify Build 11 rank audit output collapses inherited permissions and emits copy-ready comma-separated fixes.
    java -cp $testClasspath id.azzam.server.core.rank.RankPermissionAuditSummarySelfTest
    $rankAuditSummaryExitCode = $LASTEXITCODE
    if ($rankAuditSummaryExitCode -ne 0) {
        throw "AzzamCore rank-audit summary self-test failed with exit code $rankAuditSummaryExitCode. Do not install this build."
    }

    # Changed: enumerate every native AzzamCore BasicCommand, validate its dispatcher route, then exercise all argument-completion scenarios in build.js.
    if (Get-Command node -ErrorAction SilentlyContinue) {
        node .\build.js
        $commandCompletionExitCode = $LASTEXITCODE
    }
    else {
        # Changed: preserve the same comprehensive test if Node.js is not installed on the build machine.
        java -cp $testClasspath id.azzam.server.core.CommandCompletionSelfTest
        $commandCompletionExitCode = $LASTEXITCODE
    }
    if ($commandCompletionExitCode -ne 0) {
        throw "AzzamCore command-completion/registration self-test failed with exit code $commandCompletionExitCode. Do not install this build."
    }

    Write-Host "Built and smoke-tested: $jar"
}
finally {
    Pop-Location
}
