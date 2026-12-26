$ErrorActionPreference='Stop'
$base='http://127.0.0.1:18080'; $receiver='http://127.0.0.1:18081'
function Basic($s){'Basic '+[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($s))}
$admin=@{Authorization=(Basic 'operator:local-admin-password')}
$producer=@{Authorization='Bearer local-producer-key-a'}
$control=@{Authorization=(Basic 'receiver:local-receiver-password')}
function Wait-Health($url){for($i=0;$i -lt 40;$i++){try{$r=Invoke-RestMethod "$url/actuator/health" -NoProxy -TimeoutSec 2; if($r.status -eq 'UP'){return}}catch{}; Start-Sleep 2};throw "Health never UP: $url"}
function Wait-State($id,$desired,$seconds){$deadline=(Get-Date).AddSeconds($seconds);do{$r=Invoke-RestMethod "$base/api/v1/admin/events/$id" -NoProxy -Headers $admin -TimeoutSec 5;$d=$r.deliveries[0];if($d.status -eq $desired){return $d};Start-Sleep 1}while((Get-Date)-lt $deadline);throw "Expected $desired, got $($d.status)"}
function Body($id){@{eventId=$id;type='payment.succeeded';occurredAt='2026-12-25T00:00:00Z';data=@{orderId='local-verification';amountMinor=49900;currency='INR'}}|ConvertTo-Json -Depth 5 -Compress}
function Send($body){Invoke-RestMethod "$base/api/v1/events" -NoProxy -Method Post -Headers $producer -ContentType 'application/json' -Body $body -TimeoutSec 10}
Wait-Health $base; Wait-Health $receiver
$ui=Invoke-WebRequest $base -NoProxy -TimeoutSec 10; if($ui.StatusCode -ne 200 -or $ui.Content -notmatch 'Every event, accounted for'){throw 'Dashboard did not load'}
'PASS: both health endpoints and dashboard'
$body=Body ('local-happy-'+[guid]::NewGuid());$accepted=Send $body;$good=Wait-State $accepted.id 'DELIVERED' 25;$dup=Send $body;if(-not $dup.duplicate -or $dup.id -ne $accepted.id){throw 'Deduplication failed'}
"PASS: healthy delivery, stable duplicate ID, attempt count $($good.attempts_total)"
docker compose stop demo-receiver;if($LASTEXITCODE -ne 0){throw 'Receiver stop failed'}
$body2=Body ('local-outage-'+[guid]::NewGuid());$outage=Send $body2
try{$retry=Wait-State $outage.id 'RETRY_WAIT' 20;"PASS: accepted while receiver stopped; retry attempt $($retry.attempts_total)"}finally{docker compose start demo-receiver | Out-Host}
Wait-Health $receiver
$recovered=Wait-State $outage.id 'DELIVERED' 60
$attempts=Invoke-RestMethod "$base/api/v1/admin/deliveries/$($recovered.id)/attempts" -NoProxy -Headers $admin
if($attempts.Count -lt 2){throw 'Expected failed then successful attempt'}
"PASS: stopped receiver restarted, event delivered on attempt $($recovered.attempts_total)"
Invoke-RestMethod "$receiver/demo/mode" -NoProxy -Method Put -Headers $control -ContentType 'application/json' -Body '{"mode":"TIMEOUT_AFTER_COMMIT"}' | Out-Null
try{$body3=Body ('local-lost-ack-'+[guid]::NewGuid());$lost=Send $body3;$recoveredLost=Wait-State $lost.id 'DELIVERED' 50;$rs=Invoke-RestMethod "$receiver/demo/state" -NoProxy -Headers $control;$count=@($rs.effects|Where-Object {$_.event_id -eq $lost.id}).Count;if($count -ne 1 -or $recoveredLost.attempts_total -lt 2){throw "Lost acknowledgement failed: effects=$count attempts=$($recoveredLost.attempts_total)"};"PASS: lost acknowledgement retry, exactly one receiver effect, attempts $($recoveredLost.attempts_total)"}finally{Invoke-RestMethod "$receiver/demo/mode" -NoProxy -Method Put -Headers $control -ContentType 'application/json' -Body '{"mode":"OK"}' | Out-Null}
docker compose ps
'LOCAL VERIFICATION SUCCESS'