#!/usr/bin/env bash
set -euo pipefail

# Changed: run from the AzzamCore repository root so source-reading self-tests resolve their paths consistently.
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${repo_root}"

# Changed: resolve compile/provided dependencies because selected YAML regression tests load Paper's Bukkit configuration classes.
dependency_classpath_file="target/ci-test-dependencies.classpath"
mvn --batch-mode --no-transfer-progress -q \
  org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath \
  -DincludeScope=compile \
  -Dmdep.outputFile="${dependency_classpath_file}"
test -s "${dependency_classpath_file}"
dependency_classpath="$(cat "${dependency_classpath_file}")"
if [[ -z "${dependency_classpath}" ]]; then
  echo "Maven returned an empty compile/provided test classpath." >&2
  exit 1
fi
classpath="target/classes:target/test-classes:${dependency_classpath}"

# Changed: execute the source-contained regression suite with Maven-resolved API dependencies in this source-only repository.
# Overlay-dependent tests (rank integration, live shop files, FAWE manual-merge and CrazyCrates EV)
# remain in scripts/build.ps1 and require the full distribution's sibling replacement-files/docs folders.
test_classes=(
  id.azzam.server.core.UtcRateMathSelfTest
  id.azzam.server.core.UtcTimestampFormatterSelfTest
  id.azzam.server.core.RupiahFormatterSelfTest
  id.azzam.server.core.CoreCommandAccessPolicySelfTest
  id.azzam.server.core.CommandCompletionSelfTest
  id.azzam.server.core.bank.BankAccountUnlockPolicySelfTest
  id.azzam.server.core.bank.CashBankPolicySelfTest
  id.azzam.server.core.combat.CombatPolicyMathSelfTest
  id.azzam.server.core.economy.GemsQuantitySelfTest
  id.azzam.server.core.exchange.ExchangeCooldownMathSelfTest
  id.azzam.server.core.jobs.JobsPerkMathSelfTest
  id.azzam.server.core.npc.NpcSpawnLocationSourceSelfTest
  id.azzam.server.core.rank.PluginPermissionAuditPolicySelfTest
  id.azzam.server.core.rank.RankCatalogSelfTest
  id.azzam.server.core.rank.RankMutePolicySelfTest
  id.azzam.server.core.rank.RankPermissionAuditSummarySelfTest
  id.azzam.server.core.shop.BuyPriceRateMathSelfTest
  id.azzam.server.core.shop.ShopBuyPriceFileTransformerSelfTest
  id.azzam.server.core.voucher.VoucherCodeSuggestionsSelfTest
  id.azzam.server.core.voucher.VoucherExpirySelfTest
  id.azzam.server.core.voucher.VoucherRewardCatalogSelfTest
)

for test_class in "${test_classes[@]}"; do
  printf '\n==> %s\n' "${test_class}"
  java -cp "${classpath}" "${test_class}"
done

printf '\nPassed %s self-contained AzzamCore self-tests.\n' "${#test_classes[@]}"
