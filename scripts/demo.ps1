$ErrorActionPreference = "Stop"
$base = "http://127.0.0.1:18080"
$receiver = "http://127.0.0.1:18081"
function Basic($value) { return "Basic " + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($value)) }
$producer = if ($env:PRODUCER_KEY) { $env:PRODUCER_KEY } else {"local-producer-key-a"}
$adminPass = if ($env:ADMIN_PASSWORD) { $env:ADMIN_PASSWORD } else {"local-admin-password"}
$receiverPass = if ($env:RECEIVER_CONTROL_PASSWORD) { $env:RECEIVER_CONTROL_PASSWORD } else {"local-receiver-password"}
$admin = @{Authorization = (Basic "operator:$adminPass")}
$ctl = @{Authorization = (Basic "receiver:$receiverPass")}
$body = @{eventId=("demo-"+[guid]::NewGuid());type="payment.succeeded";occurredAt="2026-12-24T10:00:00Z";data=@{amountMinor=49900;currency="INR"}} | ConvertTo-Json -Depth 5
function Mode($m) { Invoke-RestMethod -Uri "$receiver/demo/mode" -Method Put -Headers $ctl -ContentType "application/json" -Body (@{mode=$m}|ConvertTo-Json) }
function Send { Invoke-RestMethod -Uri "$base/api/v1/events" -Method Post -Headers @{Authorization="Bearer $producer"} -ContentType "application/json" -Body $body }
try { Mode "FAIL_503"; Send; Start-Sleep 3; Invoke-RestMethod "$base/api/v1/admin/events?status=RETRY_WAIT" -Headers $admin; Mode "OK"; Start-Sleep 10; Invoke-RestMethod "$base/api/v1/admin/events" -Headers $admin; Send; Invoke-RestMethod "$receiver/demo/state" -Headers $ctl } finally { Mode "OK" }
