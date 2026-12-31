'use strict';

// Regression-test the PowerShell audit contract without requiring PowerShell on source-review machines.
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..', '..');
const read = (...parts) => fs.readFileSync(path.join(root, ...parts), 'utf8');
const buildScript = read('scripts', 'build.ps1');
const auditModule = read('scripts', 'BuildAudit.psm1');
const rankBenefits = read('src', 'test', 'java', 'azzam', 'core', 'rank', 'RankBenefitsSelfTest.java');
const auditSource = read('src', 'test', 'java', 'azzam', 'core', 'rank', 'CommandWhitelistAudit.java');
const auditSelfTest = read('src', 'test', 'java', 'azzam', 'core', 'rank', 'CommandWhitelistAuditSelfTest.java');

function assert(condition, message) {
  if (!condition) throw new Error(`Build-audit regression test failed: ${message}`);
}

// The only blocking path should be the actual Maven compile/package step.
assert(!buildScript.includes('Do not install this build.'), 'audit output must not tell developers not to install the build.');
assert(/mvn -U clean package[\s\S]*?if \(\$mavenExitCode -ne 0\)[\s\S]*?throw/.test(buildScript), 'Maven package failures must remain blocking.');
assert(buildScript.includes('Invoke-BuildAuditCommand') && auditModule.includes("if ($AuditOnly) { return 'Warning' }"), 'audit test failures must be classified as warnings.');
assert(auditModule.includes('$LASTEXITCODE = 0') && auditModule.includes('$commandExitCode = if ($LASTEXITCODE -ne 0)'), 'native command exit codes must survive PowerShell error-preference handling.');
assert(!buildScript.includes('Warnings are recommendations for maintainers and do not block the already-created JAR.'), 'the summary must not include redundant explanatory text.');
assert(!buildScript.includes('Build audit policy self-test'), 'internal build-tool tests must not appear in the routine build report.');
assert(!buildScript.includes('Build-audit script contract tests'), 'internal test-suite names must not appear in the routine build report.');
assert(!buildScript.includes('Build audit policy self-test failed') && !buildScript.includes('non-zero audit commands must be returned'), 'internal test failure details must not appear in the routine build report.');
assert(!buildScript.includes('Warnings are recommendations'), 'the routine report must not repeat audit policy explanations.');
assert(buildScript.includes('Write-BuildAuditLine') && auditModule.includes("'Green'") && auditModule.includes("'Yellow'") && auditModule.includes('default { $null }'), 'only PASS tags are green, WARNING tags are yellow, and suggestion text stays uncolored.');
assert(auditModule.includes('remainingText') && auditModule.includes('Write-Host $remainingText'), 'the message body must be printed without applying the status-tag color.');
assert(auditModule.includes('AUDIT )?(?:PASS|WARNING|SUGGESTION)'), 'suggestion tags must remain neutral while warning tags are highlighted.');
assert(buildScript.includes('[AUDIT WARNING]') && auditModule.includes('[AUDIT WARNING]'), 'audit findings must be printed as non-terminating console warnings.');
assert(/\$dependencyClasspathExitCode = 1[\s\S]*?try \{[\s\S]*?build-classpath[\s\S]*?catch \{/.test(buildScript), 'optional classpath helper failures must be caught and reported as warnings.');

// CommandWhitelist is optional: only a matching installed plugin JAR should activate its live-config audit.
assert(/if \(Test-OptionalPluginInstalled -PluginDirectory \$serverPluginsDirectory -PluginName 'CommandWhitelist'\)/.test(buildScript), 'live CommandWhitelist audit must be conditional on its plugin JAR.');
assert(auditModule.includes('return $false') && auditModule.includes("$_.Extension -ieq '.jar'"), 'missing optional plugins must be a silent false result.');
assert(!rankBenefits.includes('parseCommandWhitelist') && !rankBenefits.includes('allowedCommands'), 'core rank self-tests must not depend on CommandWhitelist.');
assert(!buildScript.includes('CommandWhitelist is not installed'), 'an absent optional plugin must not produce an installation warning.');
assert(auditSource.includes('Optional CommandWhitelist') && auditSelfTest.includes('External /troll registrations') && auditSelfTest.includes('groups section is the first line'), 'the optional integration audit must ignore external /troll registrations and retain parser regression tests.');
assert(!auditSource.includes('still exposes standalone /troll') && !auditSelfTest.includes('recommend /azzamcore troll instead of standalone'), 'the optional integration audit must not flag TrollBoss+ command registrations.');
assert(auditSource.includes('unexpectedRootGroups') && !auditSource.includes('MOD needs the /azzamcore root entry'), 'missing MOD root access must be reported only once through the rank command list.');
assert(buildScript.includes("'azzam.core.rank.CommandWhitelistAudit'") && buildScript.includes("'azzam.core.rank.CommandWhitelistAuditSelfTest'"), 'the optional audit and its always-on fixture self-test must be wired in.');

console.log('Build-tool checks passed.');
