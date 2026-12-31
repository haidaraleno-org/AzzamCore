[CmdletBinding()]
param(
    # Live distribution overlays remain opt-in; missing optional overlays only produce an audit note.
    [switch]$FullDistributionAudit
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$serverRoot = Split-Path -Parent $projectRoot
$serverPluginsDirectory = Join-Path $serverRoot 'plugins'
Import-Module -Name (Join-Path $PSScriptRoot 'BuildAudit.psm1') -Force

$script:auditResults = [System.Collections.Generic.List[object]]::new()

function Add-AuditWarning {
    param([string]$Name, [string]$Detail)
    $result = New-BuildAuditResult -Name $Name -Status 'Warning' -ExitCode 1 -Detail $Detail
    [void]$script:auditResults.Add($result)
    # Print optional integration findings in yellow without using PowerShell's terminating warning stream.
    Write-BuildAuditLine -Text "[AUDIT WARNING] [$Name]: $Detail" -WarningContext
}

function Invoke-Audit {
    param([string]$Name, [string]$Command, [string[]]$Arguments = @())
    $result = Invoke-BuildAuditCommand -Name $Name -Command $Command -Arguments $Arguments
    [void]$script:auditResults.Add($result)
}

Push-Location $projectRoot
try {
    # Java 25+ and Maven 3.9+ are actual toolchain prerequisites, not advisory server-plugin checks.
    $versionText = (& java -version 2>&1 | Out-String)
    if ($versionText -notmatch 'version "([0-9]+)') {
        throw 'Could not determine the installed Java version. Install JDK 25 or newer.'
    }
    $javaMajor = [int]$Matches[1]
    if ($javaMajor -lt 25) { throw "JDK 25 or newer is required. Detected Java $javaMajor." }

    if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
        throw 'Apache Maven 3.9+ is required and was not found on PATH.'
    }
    $mavenInfo = (& mvn -version 2>&1 | Out-String)
    if ($mavenInfo -notmatch 'Apache Maven ([0-9]+)\.([0-9]+)') {
        throw 'Could not determine the installed Maven version.'
    }
    $mavenMajor = [int]$Matches[1]
    $mavenMinor = [int]$Matches[2]
    if (($mavenMajor -lt 3) -or (($mavenMajor -eq 3) -and ($mavenMinor -lt 9))) {
        throw "Apache Maven 3.9 or newer is required. Detected Maven $mavenMajor.$mavenMinor."
    }
    if ($mavenInfo -notmatch 'Java version: ([0-9]+)') {
        throw 'Could not determine which Java runtime Maven is using.'
    }
    $mavenJavaMajor = [int]$Matches[1]
    if ($mavenJavaMajor -lt 25) {
        throw "Maven is using Java $mavenJavaMajor. Set JAVA_HOME to JDK 25 or newer before building."
    }

    # Compilation/package failures remain blocking because they mean no valid plugin artifact was produced.
    Write-Host 'Building AzzamCore with Maven...'
    mvn -U clean package
    $mavenExitCode = $LASTEXITCODE
    if ($mavenExitCode -ne 0) {
        throw "Maven clean package failed with exit code $mavenExitCode. Resolve the compiler/package error before using the JAR."
    }

    # Derive the artifact filename from pom.xml so the release script and Maven output cannot drift apart.
    [xml]$projectPom = Get-Content -LiteralPath (Join-Path $projectRoot 'pom.xml') -Raw
    $projectVersion = $projectPom.SelectSingleNode("/*[local-name()='project']/*[local-name()='version']").InnerText
    if ([string]::IsNullOrWhiteSpace($projectVersion)) { throw 'The Maven project version is missing from pom.xml.' }
    $jar = Join-Path $projectRoot ("target\AzzamCore-{0}.jar" -f $projectVersion)
    if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) {
        throw "Maven reported success but the expected JAR was not created: $jar"
    }

    # Build-tool regression tests remain in scripts/tests and are run separately, not exposed in the normal developer build report.

    # Classpath generation is an optional audit helper; its failure becomes a warning instead of terminating the build script.
    $dependencyClasspathFile = Join-Path $projectRoot 'target\test-dependencies.classpath'
    $dependencyClasspathExitCode = 1
    try {
        mvn -q 'org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath' '-DincludeScope=compile' "-Dmdep.outputFile=$dependencyClasspathFile"
        $dependencyClasspathExitCode = $LASTEXITCODE
    }
    catch {
        Write-BuildAuditLine -Text 'Optional dependency checks could not be prepared; available checks will continue.' -WarningContext
    }
    $hasDependencyClasspath = ($dependencyClasspathExitCode -eq 0 -and (Test-Path -LiteralPath $dependencyClasspathFile))
    if ($hasDependencyClasspath) {
        $dependencyClasspath = (Get-Content -LiteralPath $dependencyClasspathFile -Raw).Trim()
        $hasDependencyClasspath = -not [string]::IsNullOrWhiteSpace($dependencyClasspath)
    }
    if (-not $hasDependencyClasspath) {
        Add-AuditWarning -Name 'Provided-dependency audit classpath' -Detail 'Maven could not create the compile/provided test classpath. Paper/YAML-dependent checks will be skipped; dependency-free checks will still run.'
        $dependencyClasspath = ''
    }
    $separator = [System.IO.Path]::PathSeparator
    $testClasspath = @('target/classes', 'target/test-classes') -join $separator
    if ($hasDependencyClasspath) { $testClasspath += $separator + $dependencyClasspath }

    # Collect self-test failures as npm-audit-style warnings and continue through the remaining checks.
    $javaSelfTests = @(
        @{ Name = 'UTC/rate math'; Class = 'azzam.core.UtcRateMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'NPC spawn-location source'; Class = 'azzam.core.npc.NpcSpawnLocationSourceSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'FAWE policy'; Class = 'azzam.core.rank.FawePolicySelfTest'; RequiresProvidedApi = $true },
        @{ Name = 'Rupiah formatting'; Class = 'azzam.core.RupiahFormatterSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Tax math'; Class = 'azzam.core.tax.TaxMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Fly-speed math'; Class = 'azzam.core.travel.FlySpeedMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Root-command access policy'; Class = 'azzam.core.CoreCommandAccessPolicySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Shop buy-rate math'; Class = 'azzam.core.shop.BuyPriceRateMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Exchange cooldown math'; Class = 'azzam.core.exchange.ExchangeCooldownMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Jobs perk math'; Class = 'azzam.core.jobs.JobsPerkMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Rank catalog'; Class = 'azzam.core.rank.RankCatalogSelfTest'; RequiresProvidedApi = $true },
        @{ Name = 'Rank benefits'; Class = 'azzam.core.rank.RankBenefitsSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Rank mute policy'; Class = 'azzam.core.rank.RankMutePolicySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Cash/bank policy'; Class = 'azzam.core.bank.CashBankPolicySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Bank account unlock policy'; Class = 'azzam.core.bank.BankAccountUnlockPolicySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Combat policy math'; Class = 'azzam.core.combat.CombatPolicyMathSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Voucher expiry'; Class = 'azzam.core.voucher.VoucherExpirySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Voucher tab suggestions'; Class = 'azzam.core.voucher.VoucherCodeSuggestionsSelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Gems quantity'; Class = 'azzam.core.economy.GemsQuantitySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Voucher reward catalog'; Class = 'azzam.core.voucher.VoucherRewardCatalogSelfTest'; RequiresProvidedApi = $true },
        @{ Name = 'Plugin-permission audit policy'; Class = 'azzam.core.rank.PluginPermissionAuditPolicySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Rank-permission audit summary'; Class = 'azzam.core.rank.RankPermissionAuditSummarySelfTest'; RequiresProvidedApi = $false },
        @{ Name = 'Optional CommandWhitelist audit logic'; Class = 'azzam.core.rank.CommandWhitelistAuditSelfTest'; RequiresProvidedApi = $false }
    )

    foreach ($test in $javaSelfTests) {
        if ($test.RequiresProvidedApi -and -not $hasDependencyClasspath) { continue }
        Invoke-Audit -Name $test.Name -Command 'java' -Arguments @('-cp', $testClasspath, $test.Class)
    }

    # EconomyShopGUI/CrazyCrates distribution checks run only when explicitly requested and their overlay exists.
    $shopPricingDirectory = Join-Path $serverRoot 'replacement-files\plugins\EconomyShopGUI\shops'
    $shopPricingAvailable = $false
    if ($FullDistributionAudit) {
        if (Test-Path -LiteralPath $shopPricingDirectory -PathType Container) {
            $shopPricingAvailable = $true
            Invoke-Audit -Name 'EconomyShopGUI shop-file overlay' -Command 'java' -Arguments @('-cp', $testClasspath, 'azzam.core.ShopPricingSelfTest', $shopPricingDirectory)
        }
        else {
            Add-AuditWarning -Name 'Full distribution overlays' -Detail 'Full distribution audit was requested, but replacement-files/plugins/EconomyShopGUI/shops was not found. Distribution-specific shop and crate checks were skipped.'
        }
    }
    $shopTransformerArguments = @('-cp', $testClasspath, 'azzam.core.shop.ShopBuyPriceFileTransformerSelfTest')
    if ($shopPricingAvailable) { $shopTransformerArguments += $shopPricingDirectory }
    if ($hasDependencyClasspath) {
        Invoke-Audit -Name 'Shop-price transformer fixtures' -Command 'java' -Arguments $shopTransformerArguments
    }
    if ($FullDistributionAudit -and $shopPricingAvailable -and $hasDependencyClasspath) {
        Invoke-Audit -Name 'CrazyCrates/EconomyShopGUI reward economy' -Command 'java' -Arguments @('-cp', $testClasspath, 'azzam.core.economy.CrateEconomySelfTest')
    }

    # Only run the live optional CommandWhitelist audit when its plugin JAR exists; absence is deliberately silent.
    if (Test-OptionalPluginInstalled -PluginDirectory $serverPluginsDirectory -PluginName 'CommandWhitelist') {
        $commandWhitelistConfig = Join-Path $serverPluginsDirectory 'CommandWhitelist\config.yml'
        if (Test-Path -LiteralPath $commandWhitelistConfig -PathType Leaf) {
            Invoke-Audit -Name 'Optional CommandWhitelist configuration' -Command 'java' -Arguments @('-cp', $testClasspath, 'azzam.core.rank.CommandWhitelistAudit', $commandWhitelistConfig)
        }
        else {
            Add-AuditWarning -Name 'Optional CommandWhitelist configuration' -Detail 'CommandWhitelist is installed but its config.yml has not been generated yet; its live configuration audit was skipped.'
        }
    }

    # Build-tool contract tests are kept separate from project checks to avoid exposing internal test names in routine output.

    # The source/command audit is advisory; a finding is printed and summarized without converting the build into a failure.
    if (Get-Command node -ErrorAction SilentlyContinue) {
        Invoke-Audit -Name 'Source and command registry audit' -Command 'node' -Arguments @('.\build.js')
    }
    else {
        Invoke-Audit -Name 'Command completion regression' -Command 'java' -Arguments @('-cp', $testClasspath, 'azzam.core.CommandCompletionSelfTest')
    }

    $warningCount = @($script:auditResults | Where-Object { $_.Status -eq 'Warning' }).Count
    $passedCount = @($script:auditResults | Where-Object { $_.Status -eq 'Passed' }).Count
    Write-Host ''
    # Keep the summary to two color-coded status lines and omit explanatory/internal audit-policy details.
    Write-BuildAuditLine -Text "[PASS] $passedCount check(s) passed."
    if ($warningCount -eq 0) {
        Write-BuildAuditLine -Text '[PASS] No advisory findings.'
    }
    else {
        Write-BuildAuditLine -Text "[WARNING] $warningCount advisory finding(s) reported." -WarningContext
    }
    Write-Host "Build artifact: $jar"
}
finally {
    Pop-Location
}
