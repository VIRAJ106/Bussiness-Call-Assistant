# Try an order from a browser

Run the [local launcher](README.md#run-the-project), then use another PowerShell terminal. These examples assume its default gateway address. Use a new test account and a unique password. The data belongs to the local test stack.

## Create a shop

```powershell
$api = 'http://127.0.0.1:18080/v1'
$account = @{
    tenantName = 'Corner Shop'
    email = Read-Host 'Test shop email'
    password = Read-Host 'Test shop password (8 or more characters)' -MaskInput
}
$token = Invoke-RestMethod -Uri "$api/auth/register" -Method Post -ContentType 'application/json' -Body ($account | ConvertTo-Json)
$headers = @{ Authorization = "Bearer $($token.access_token)" }

function Invoke-ShopApi($route, $body, $method = 'Post') {
    Invoke-RestMethod -Uri "$api/$route" -Method $method -Headers $headers -ContentType 'application/json' -Body ($body | ConvertTo-Json -Depth 6)
}

$location = Invoke-ShopApi 'locations' @{ name = 'Main shop' }
$item = Invoke-ShopApi 'items' @{ name = 'Green Tea'; sku = 'TEA-01'; pricePaise = 1250 }
Invoke-ShopApi 'stock/receive' @{ itemId = $item.id; locationId = $location.id; qty = 10 }
$doc = [guid]::NewGuid()
Invoke-ShopApi "knowledge/documents/$doc" @{ kind = 'faq'; title = 'Opening hours'; body = 'We open at 9 am every weekday.' } 'Put'
```

Use PowerShell 7.1+ for `-MaskInput`. The access token lasts 15 minutes by default. For another session use `POST /v1/auth/login` with the email and password and refresh the Authorization header.

## Try manual approval

1. Visit [DayClose](http://127.0.0.1:18080/) and sign in with the same credentials. Enter a test recipient such as `+12025550123` before starting the call to see a mock notification.
2. Ask “What are your opening hours?” and “Do you have Green Tea?” The assistant should find the FAQ and report 10 available.
3. Say or type “Reserve two”. The offer does not move stock until you say “Yes”. The service then holds two units for 30 minutes and submits an order.
4. Open **Owner approvals**. Check the reference and amount, then choose **Approve**. After processing, the stock should show eight on hand and zero reserved. Rejecting an order releases its holds.
5. Check the stored result and mock delivery history.

```powershell
Invoke-RestMethod "$api/stock/$($item.id)/$($location.id)" -Headers $headers
Invoke-RestMethod "$api/commitments?state=committed" -Headers $headers
(Invoke-RestMethod "$api/notifications" -Headers $headers).notifications
```

## Enable a limited shop policy

```powershell
$rule = [guid]::NewGuid()
Invoke-ShopApi "policies/$rule" @{
    name = 'Small tea orders'
    enabled = $true
    priority = 10
    action = 'auto_approve'
    conditions = @{ type = 'order'; max_total_paise = 2500; max_quantity = 2 }
} 'Put'
```

This example applies to **all products** within both limits. A two-unit order at ₹12.50 each qualifies. A three-unit order waits for the owner. Rules sort by descending priority. At the same priority, `require_approval` takes precedence. Auto-approval requires type `order` and both integer limits. A rule may be disabled with PUT or removed with DELETE. Only the owner can manage rules.

## Endpoint reference

All paths below use the `/v1` prefix and the gateway's bearer token.

| Operation | Contract |
| --- | --- |
| Create an order without voice | Generate a UUID once. POST `/reservations` for each line with that `commitmentId`, `itemId`, `locationId`, `qty` and `customerRef`. POST `/commitments` with the same `commitmentId`, `customerRef`, `type: "order"` and `lines`. Each line includes its `reservationId`, `itemId`, `locationId`, `qty` and integer `pricePaise`. The reservation response uses `reservation_id`. |
| Review | GET `/commitments?state=pending_approval`. POST `/commitments/{id}/approve` or `/reject` with a JSON `reason`. HTTP 202 acknowledges the decision. GET `/commitments/{id}` to see the result. |
| Knowledge | PUT or DELETE `/knowledge/documents/{uuid}`. Kinds are `faq`, `catalog`, and `policy`. POST `/knowledge/search` or `/knowledge/ask` with `{"question":"Opening hours?","limit":3}`. Results cite the document ID, title, passage and excerpt. |
| Voice | POST `/calls/chat` with `message` and optional `customerRef` on the first turn. Include the returned `sessionId` on later turns. DELETE `/calls/session/{id}` to end the call. The browser uses equivalent `/voice` routes. |
| Notifications | GET `/notifications` returns the last 100 entries and a mock flag. POST `/notifications` with `recipient`, `channel`, `templateId`, `data`, optional `priority` (1–10) and ISO 8601 `scheduledAt`. |

## Notification delivery

Example of a scheduled mock SMS reminder in PowerShell.

```powershell
Invoke-ShopApi 'notifications' @{
    recipient = '+12025550123'
    channel = 'SMS'
    templateId = 'reminder'
    data = @{ message = 'Pickup is ready.' }
    scheduledAt = [DateTime]::UtcNow.AddMinutes(10).ToString('o')
}
```

For WhatsApp choose `WHATSAPP` and `reminder_whatsapp`. The local launcher forces mock delivery. For a separately deployed notification service, configure `DAYCLOSE_SMS_ENABLED=true`, `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` and, for WhatsApp, `TWILIO_WHATSAPP_FROM`. Use an authorized sender and a valid customer phone number. Omit `customerRef` if no notification should be queued. Never commit provider credentials.

`SENT` records mock success or provider acceptance. Handset delivery is unverified. A worker crash after provider acceptance and before saving the result can cause a retry. Inspect provider records before manually retrying a failed delivery.
