param(
    [Parameter(Mandatory)][string]$Image,
    [ValidatePattern('^[a-z][a-z0-9-]+$')][string]$Label = 'measurement',
    [ValidateRange(100,25000)][int]$SmallRows = 500,
    [ValidateRange(100,25000)][int]$MediumRows = 5000,
    [ValidateRange(4,60)][int]$Seconds = 8,
    [switch]$LockProbe
)
$ErrorActionPreference = 'Stop'
if ($SmallRows -gt $MediumRows) { throw 'SmallRows cannot exceed MediumRows' }
$project = 'spendwise-m010-' + [guid]::NewGuid().ToString('N').Substring(0,10)
$result = Join-Path $PSScriptRoot "results/$Label-$project"
New-Item -ItemType Directory -Path $result | Out-Null
Push-Location (Split-Path -Parent $PSScriptRoot)
$keys = @('DB_USERNAME','DB_PASSWORD','JWT_SECRET','APP_VERIFICATION_BASE_URL','APP_AUTH_EMAIL_VERIFICATION_REQUIRED',
    'MAILTRAP_USERNAME','MAILTRAP_PASSWORD','BENCH_BACKEND_IMAGE','BENCH_URL','BENCH_TOKEN','BENCH_PAGE',
    'BENCH_ROUTE','BENCH_VUS','BENCH_DURATION')
$previous = @{}
foreach ($key in $keys) { $previous[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
$env:DB_USERNAME='benchmark_local'
$env:DB_PASSWORD=[guid]::NewGuid().ToString('N')
$env:JWT_SECRET=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$env:APP_VERIFICATION_BASE_URL='http://localhost'
$env:APP_AUTH_EMAIL_VERIFICATION_REQUIRED='false'
$env:MAILTRAP_USERNAME=''
$env:MAILTRAP_PASSWORD=''
$env:BENCH_BACKEND_IMAGE=$Image
$env:BENCH_URL='http://backend:8080'
$compose=@('compose','--env-file','.env.example','-p',$project,'-f','docker-compose.yml','-f','benchmarks/compose.yml')
$psql=@('exec','-T','db','psql','-X','-U','benchmark_local','-d','spendWise','-v','ON_ERROR_STOP=1','-Atq')
$k6Image='grafana/k6:1.0.0'
$started=$false

function Sql($query) {
    $value=docker @compose @psql -c $query
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL diagnostic failed' }
    $value
}
function Api($method,$path,$body=$null,$token=$env:BENCH_TOKEN) {
    $req=@{Method=$method;Uri="$base/api/$path";TimeoutSec=30;ContentType='application/json'}
    if ($null -ne $body) { $req.Body=$body | ConvertTo-Json -Depth 10 -Compress }
    if ($token) { $req.Headers=@{Authorization="Bearer $token"} }
    Invoke-RestMethod @req
}
function Equal($expected,$value,$message) {
    if ($expected -is [decimal]) { $value = [decimal]$value }
    if ($expected -ne $value) { throw "$message did not match expected value $expected" }
}
function Start-Stack {
    docker @compose up -d --no-build --wait --wait-timeout 120 db backend
    if ($LASTEXITCODE -ne 0) { throw 'Local benchmark startup failed' }
    $script:base="http://$(docker @compose port backend 8080)"
}
function K6($name,$vus,$duration,$route='') {
    $env:BENCH_VUS="$vus"
    $env:BENCH_DURATION="$($duration)s"
    $env:BENCH_ROUTE=$route
    $sample=$null
    if ($name -ne 'warmup') {
        $sample=Start-Job -ArgumentList $ids[0],$ids[1],$base,$env:BENCH_TOKEN,(Join-Path $result "$size-$name-resources.jsonl") -ScriptBlock {
            param($backend,$db,$base,$token,$path)
            while ($true) {
                $row=@{ at=[DateTime]::UtcNow.ToString('o'); metrics=@{} }
                $row.docker=@(docker stats --no-stream --format '{{json .}}' $backend $db | ForEach-Object { $_ | ConvertFrom-Json })
                foreach ($metric in 'hikaricp.connections.active','hikaricp.connections.idle','hikaricp.connections.pending','hikaricp.connections.acquire','process.cpu.usage','jvm.memory.used','jvm.gc.pause','http.server.requests') {
                    try {
                        $row.metrics[$metric]=(Invoke-RestMethod "$base/actuator/metrics/$metric" -Headers @{Authorization="Bearer $token"} -TimeoutSec 2).measurements
                    } catch { }
                }
                $row | ConvertTo-Json -Depth 10 -Compress | Add-Content -LiteralPath $path
            }
        }
    }
    try {
        $argsForK6=@('run','--rm','--network',"$($project)_default",'--mount',"type=bind,source=$PSScriptRoot/k6,target=/scripts,readonly")
        foreach($key in 'BENCH_TOKEN','BENCH_URL','BENCH_VUS','BENCH_DURATION','BENCH_ROUTE','BENCH_PAGE'){$argsForK6+=@('-e',$key)}
        $output=docker @argsForK6 $k6Image run --quiet /scripts/read.js
        $code=$LASTEXITCODE
        $output | Set-Content -Encoding utf8 (Join-Path $result "$size-$name.json")
        if ($code -ne 0) { throw "k6 failed: $name" }
        $summary=$output | Out-String | ConvertFrom-Json
        "$size $($name): p95=$($summary.duration.'p(95)') ms rps=$($summary.requests.rate) failures=$($summary.failures)"
    } finally {
        if ($sample) { Stop-Job $sample; Remove-Job $sample }
    }
}
function Count-Sql($name,[scriptblock]$request) {
    $null=Sql 'select pg_stat_statements_reset()'
    $clock=[Diagnostics.Stopwatch]::StartNew()
    $response=& $request
    $clock.Stop()
    $query=@"
select json_build_object('statements',sum(calls),'server_ms',round(sum(total_exec_time)::numeric,3),
    'wallet_lock_ms',round((sum(total_exec_time) filter (
        where query ilike '%wallets%' and query ~* ' for (no key )?update'))::numeric,3))
from pg_stat_statements
where query ~* '^(select|insert|update|delete)' and (query ~* ' (from|into) ' or query ~* '^update ')
    and query not ilike '%pg_stat_statements%'
"@
    @{name=$name;elapsed_ms=$clock.Elapsed.TotalMilliseconds;sql=((Sql $query) | ConvertFrom-Json)} |
        ConvertTo-Json -Compress | Add-Content -LiteralPath (Join-Path $result "$size-sql.jsonl")
    $response
}
function Measure-WalletWait {
    # Observe the holder sleeping only after PostgreSQL has locked the row.
    $holder=Start-Job -ArgumentList $ids[1] -ScriptBlock {
        param($db)
        $query=@"
BEGIN;
SELECT w.id FROM wallets w JOIN users u ON u.id=w.user_id
WHERE u.username='benchmark_owner' AND w.wallet_name='Cash' FOR UPDATE OF w;
SELECT pg_sleep(2);
COMMIT;
"@
        docker exec -e PGAPPNAME=benchmark_lock_holder $db psql -X -v ON_ERROR_STOP=1 -U benchmark_local -d spendWise -Atq -c $query
        if($LASTEXITCODE -ne 0) { throw 'Wallet lock holder failed' }
    }
    try {
        $deadline=[DateTime]::UtcNow.AddSeconds(15)
        do {
            $ready=Sql "select count(*) from pg_stat_activity where application_name='benchmark_lock_holder' and wait_event='PgSleep'"
            if($ready -eq '1') { break }
            if([DateTime]::UtcNow -gt $deadline -or $holder.State -eq 'Failed') { throw 'Wallet lock holder did not acquire the row' }
            Start-Sleep -Milliseconds 100
        } while ($true)
        $expense=Count-Sql 'expense with controlled lock contention' { Api Post 'expenses/createExpense' @{
            title='Benchmark contended expense';amount=1.25;walletName='Cash';categoryName='Food';
            expenseAt=[DateTimeOffset]::UtcNow.ToString('o');status='ACTIVE' } }
        Equal ($balance-1.25d) (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Contended debit'
        $null=Api Patch "expenses/$($expense.id)/void"
        Equal $balance (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Contended debit reversal'
        $measurement=Get-Content (Join-Path $result "$size-sql.jsonl") -Tail 1 | ConvertFrom-Json
        if ($measurement.sql.wallet_lock_ms -lt 500) { throw 'The wallet query did not wait for the controlled lock' }
        $measurement | ConvertTo-Json -Depth 4 -Compress
    } finally {
        Stop-Job $holder
        Remove-Job $holder
    }
}
try {
    docker @compose config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Invalid benchmark Compose configuration' }
    docker image inspect $Image --format '{{.Id}}'
    if ($LASTEXITCODE -ne 0) { throw 'Build the application image first' }
    docker image inspect $k6Image --format '{{.Id}}' *> $null
    if ($LASTEXITCODE -ne 0) {
        docker pull $k6Image
        if ($LASTEXITCODE -ne 0) { throw 'Could not fetch k6' }
    }
    $started=$true
    Start-Stack
    $ids=@(docker @compose ps -q backend)+@(docker @compose ps -q db)
    docker info --format 'CPUs={{.NCPU}} MemoryBytes={{.MemTotal}}' | Set-Content (Join-Path $result 'capacity.txt')
    foreach ($name in 'owner','debtor') {
        $account=@{username="benchmark_$name";name='Synthetic Benchmark';email="$name@example.test";
            phoneNumber=$(if ($name -eq 'owner') {'9100001001'} else {'9100001002'});
            password=[guid]::NewGuid().ToString('N').Substring(0,16)}
        $registered=Api Post 'v1/auth/register' $account ''
        $login=Api Post 'v1/auth/login' @{username=$account.username;password=$account.password} ''
        Equal 'Cash' $registered.walletName 'Default wallet'
        if ($name -eq 'owner') { $env:BENCH_TOKEN=$login.authToken; $ownerId=$registered.id }
        else { $debtorToken=$login.authToken }
    }
    foreach ($dataset in @(@{name='small';rows=$SmallRows},@{name='medium';rows=$MediumRows})) {
        $size=$dataset.name
        $rows=$dataset.rows
        $env:BENCH_PAGE=[math]::Floor($rows*0.8/20).ToString()
        Get-Content -Raw benchmarks/seed/financial.sql | docker @compose @psql -v "rows=$rows" | Set-Content (Join-Path $result "$size-counts.json")
        if ($LASTEXITCODE -ne 0) { throw 'Seeding failed' }
        Get-Content -Raw benchmarks/seed/plans.sql | docker @compose @psql -v "deep=$([int]$env:BENCH_PAGE*20)" | Set-Content (Join-Path $result "$size-plans.txt")
        if ($LASTEXITCODE -ne 0) { throw 'Plan capture failed' }
        $active=[int]($rows-[math]::Floor($rows/7)+[math]::Floor($rows/70))
        $settled=[int](5*[math]::Floor($rows/20)+5*[math]::Floor($rows/40))
        $spent=$active*20-$settled
        $balance=50.15d*$rows-$active*20
        Equal $balance (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Seeded owner balance'
        Equal (900000-$settled) (Api Get 'wallets/getWallet?walletName=Cash' $null $debtorToken).currentBalance 'Seeded debtor balance'
        Equal $spent (Api Get 'analytics/spent-this-month') 'Monthly spending'
        Equal $spent (Api Get 'analytics/spending-by-category').spent 'Category spending'
        if ($LockProbe) {
            Measure-WalletWait
            return
        }
        K6 'warmup' 1 5
        $null=Count-Sql 'category' { Api Get 'analytics/spending-by-category' }
        $null=Count-Sql 'expense page' { Api Get 'expenses/getExpenses?size=20' }
        $null=Count-Sql 'income search' { Api Get 'incomes/getIncome?source=payroll&size=20' }
        $null=Count-Sql 'settlement page' { Api Get 'settlements/my?size=20' }
        if ($size -eq 'small') { K6 'mixed-1' 1 $Seconds }
        else {
            foreach ($vus in 1,5,10) { K6 "mixed-$vus" $vus $Seconds }
            foreach ($repeat in 1..3) { K6 "categories-$repeat" 5 $Seconds 'categories' }
        }
        foreach ($repeat in 1..3) {
            $expense=Count-Sql "create-$repeat" { Api Post 'expenses/createExpense' @{
                title='Benchmark reversible expense';amount=1.25;walletName='Cash';categoryName='Food';
                expenseAt=[DateTimeOffset]::UtcNow.ToString('o');status='ACTIVE' } }
            Equal ($balance-1.25d) (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Expense debit'
            $void=Count-Sql "void-$repeat" { Api Patch "expenses/$($expense.id)/void" }
            Equal 'VOIDED' $void.status 'Expense reversal status'
            Equal $balance (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Expense reversal balance'
        }
    }
    docker @compose down --timeout 20
    if ($LASTEXITCODE -ne 0) { throw 'Controlled shutdown failed' }
    Start-Stack
    Equal $balance (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Persisted owner balance'
    Equal $spent (Api Get 'analytics/spent-this-month') 'Persisted monthly spending'
    $shareId=Sql 'select id from expense_shares where remaining_amount = 10 order by id limit 1'
    foreach ($amount in 3.25,6.75) {
        $null=Count-Sql "settle-$amount" { Api Post "settlements/expense-shares/$shareId" @{
          amount=$amount;walletName='Cash';categoryName='Food';receiverId=$ownerId } $debtorToken }
    }
    Equal (900000-$settled-10) (Api Get 'wallets/getWallet?walletName=Cash' $null $debtorToken).currentBalance 'Settled debtor balance'
    Equal 'SETTLED|0.00' (Sql "select status,remaining_amount from expense_shares where id='$shareId'") 'Fully settled share'
    Equal 2 (Sql "select count(*) from settlements where expense_share_id='$shareId'") 'Partial and final settlement rows'
    $income=Count-Sql 'create income' { Api Post 'incomes/createIncome' @{
        source='Benchmark extra income';amount=2.50;walletName='Cash';incomeAt=[DateTimeOffset]::UtcNow.ToString('o') } }
    Equal 2.50 $income.amount 'Income amount'
    Equal ($balance+2.50d) (Api Get 'wallets/getWallet?walletName=Cash').currentBalance 'Income credit'
    "PASS: balances, reversals, settlements and persistence. Results: $result"
} finally {
    try {
        if ($started) {
            docker @compose down --timeout 20 --volumes
            if ($LASTEXITCODE -ne 0) { throw "Cleanup failed for $project" }
            if ((docker ps -aq --filter "label=com.docker.compose.project=$project") -or
                (docker network ls -q --filter "label=com.docker.compose.project=$project") -or
                (docker volume ls -q --filter "label=com.docker.compose.project=$project")) { throw "Resources remain for $project" }
        }
    } finally {
        foreach ($key in $keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
        Pop-Location
    }
}
