# Pagos en línea (Culqi), cuenta de depósito y regla de deuda en reservas

Guía para quienes integran la web (Angular) y la app móvil (Flutter) con payment-service.
Todas las rutas pasan por el API Gateway (`/api/v1/...`) con `Authorization: Bearer <JWT de IAM>`.

## 1. Pagar una cuota con tarjeta

### 1.1 Tokenizar la tarjeta (solo en el cliente)

- Usa Culqi.js / Culqi Checkout con la **llave pública** (`pk_test_...` en pruebas). El número de tarjeta nunca llega a Edifika.
- La **llave secreta** (`sk_...`) solo vive en el backend (`CULQI_SECRET_KEY`). No la pongas en la web, en la app ni en el repositorio.
- Culqi devuelve un token `tkn_...`.
- **App móvil (ya implementado):** "Mis deudas" → "Pagar con tarjeta" (`card_payment_screen.dart`). Tokeniza con `--dart-define=CULQI_PUBLIC_KEY=pk_test_...`; sin esa llave envía `sim_<número>` (requiere el backend con `PAYMENT_GATEWAY_PROVIDER=simulated`). La cuenta de depósito se muestra siempre; si el edificio no tiene una, la app muestra una cuenta de ejemplo ("Banco Demo").
- 3D Secure no está soportado: si Culqi pide revisión, el pago responde `REJECTED` / `GENERIC_DECLINE`.

### 1.2 Enviar el pago

```
POST /api/v1/payments/online
Idempotency-Key: <UUID v4 nuevo por cada intento de pago>
Content-Type: application/json

{ "debtId": 15, "paymentMethod": "CULQI", "culqiToken": "tkn_test_..." }
```

- `debtId` es el id de la cuota (`fees`). También se acepta `feeId`.
- **No envíes el monto.** El servidor cobra el saldo de la cuota.
- `email` solo hace falta si el JWT no trae el email. IAM lo pone en el `sub`, así que normalmente no se envía.
- La `Idempotency-Key`:
  - Genera una nueva cada vez que el usuario pulsa "Pagar".
  - Si la red falla y reintentas **el mismo** intento, reutiliza la misma key: obtendrás `200` con el mismo resultado y sin cobrar dos veces.

| HTTP | Significado | Qué mostrar |
|---|---|---|
| 201 `status=APPROVED` | Pagado. Ya existe el pago y el recibo. | Pantalla de pago confirmado (ver 1.3). |
| 201 `status=REJECTED` | La tarjeta fue rechazada. La cuota sigue libre. | `declineMessage` tal cual; ya viene en castellano y es apto para el usuario. |
| 200 `replayed=true` | Repetiste la misma `Idempotency-Key`. | El resultado del intento original. |
| 400 | Falta la `Idempotency-Key`, el token o algún dato. | `message` |
| 403 | La cuota no es de tu departamento. | `message` |
| 404 | La cuota no existe. | `message` |
| 409 | La cuota ya está pagada o anulada, hay otro pago en curso, la key ya se usó en otro pago, o el edificio no tiene cuenta de depósito. | `message` |
| 502 | La pasarela no respondió. Si el body trae `outcomeUnknown=true`, el pago quedó **en verificación**. | `message`. **No reintentes.** La administración lo confirma o rechaza. |

### 1.3 Respuesta (`OnlinePaymentResource`)

```json
{
  "id": 3, "debtId": 15, "userId": 7, "unitId": 101, "buildingId": 1,
  "amount": 250.00, "currency": "PEN", "paymentDate": "2026-12-02T19:20:00",
  "paymentMethod": "CULQI", "status": "APPROVED",
  "declineReason": null, "declineMessage": null,
  "paymentId": 55, "receiptId": 66, "receiptNumber": "REC-2026-000066",
  "providerTransactionId": "chr_test_...", "cardLastFour": "1111", "cardBrand": "Visa",
  "depositAccount": { "bankName": "Banco Demo", "accountHolder": "Junta de Propietarios Torre A", "accountNumberMasked": "****4011" },
  "replayed": false
}
```

**Pantalla de pago confirmado:**
- Monto, cuota, fecha.
- `cardBrand ****cardLastFour`.
- `providerTransactionId` como "Operación Culqi".
- `receiptNumber`.
- "Depositado en: banco · cuenta enmascarada · titular", con el texto pequeño "Cuenta del edificio <nombre>".

**Otras consultas:**
- `GET /api/v1/payments/online/{id}`
- `GET /api/v1/payments/online/user/{userId}`
- `GET /api/v1/payments/online/user/{userId}/year/{year}`

**Los pagos aprobados también aparecen en `GET /api/v1/payments`** con `method: "CULQI"` y los campos nuevos `cardLastFour`, `cardBrand`, `depositBankName`, `depositAccountHolder`, `depositAccountMasked` y `settlementId`. Los recibos (`/payments/receipts`) traen `depositBankName`, `depositAccountHolder` y `depositAccountMasked`.

**Etiqueta del método:** `CULQI` = "Tarjeta (Culqi)".

### 1.4 Administración (web)

| Ruta | Uso |
|---|---|
| `GET /api/v1/payments/online/pending-review` | Intentos en curso o en verificación de mis edificios. |
| `PUT /api/v1/payments/online/{id}/confirm` | Aprobar, tras verificar el cargo en el panel de Culqi. Body opcional: `{ "provider": "CULQI", "providerTransactionId": "chr_...", "responseMessage": "..." }` |
| `PUT /api/v1/payments/online/{id}/reject` | Rechazar. La cuota queda libre. |
| `PUT /api/v1/payments/{id}/void` | Con un pago CULQI responde **409** ("Los pagos con tarjeta se devuelven con un reembolso, no se anulan"). El reembolso es la fase 2 (ver 5). |

**Bloqueo contra pago doble:** mientras una cuota tiene un intento `PROCESSING` o `PENDING_VERIFICATION`, responden 409:
- el registro manual (`POST /payments`)
- la confirmación de avisos (`/notices/{id}/confirm`)
- el registro desde un abono bancario
- la anulación de la cuota
- un nuevo `POST /online`

## 2. Cuenta de depósito referencial (demo)

| Ruta | Quién | Qué devuelve |
|---|---|---|
| `GET /api/v1/payments/deposit-accounts/buildings/{buildingId}` | Residente del edificio | `accountNumber` y `cci` enmascarados (`****1234`), `masked: true`. |
| | ADMIN del edificio | Número completo. |
| | Residente de otro edificio | 403 |
| | Edificio sin cuenta | 404 |
| `PUT /api/v1/payments/deposit-accounts/buildings/{buildingId}` | Solo ADMIN del edificio | Body: `{ bankName, accountHolder, accountNumber, cci?, currency? }` |

- Al aprobarse un pago en línea se guarda una **copia** de la cuenta (banco, titular y número enmascarado) en el intento, el pago y el recibo. Si después se cambia la cuenta, los pagos anteriores conservan la cuenta a la que "se depositaron".
- Muestra siempre la cuenta con el texto "Cuenta del edificio <nombre>".
- `summary`, `overview` y el reporte financiero de report-service traen `depositAccount` con el número enmascarado.

## 3. Liquidaciones de Culqi (ADMIN, simuladas)

1. **Registrar la liquidación:** `POST /api/v1/payments/bank/culqi-settlements` con `{ buildingId, settlementDate, culqiReference, paymentIds[], grossAmount, commissionAmount, igvAmount, netAmount }`.
   - Los montos son los del reporte de Culqi; el servidor no los calcula.
   - Valida que el bruto sea la suma de los pagos y que el neto sea bruto − comisión − IGV (si no, 400).
   - Responde 409 si algún pago es de otro edificio, no es CULQI o ya está en otra liquidación.
2. **Conciliar con el banco:** `PUT /api/v1/payments/bank/culqi-settlements/{id}/match` con `{ movementId }`, el abono **neto** del banco.
   - Marca los pagos como conciliados.
   - Registra la comisión + IGV como gasto `ADMINISTRATIVE` del proveedor "Culqi".
3. La conciliación automática y el emparejamiento uno a uno ya **no** toman pagos CULQI; emparejar un pago CULQI a mano responde 400.

**Campos nuevos en los reportes:**
- `summary`: `collectedByMethod`, `collectedCulqi`, `culqiPendingSettlement`, `culqiPayments[]`, `depositAccount`.
- `overview`: `collectedOnline` y `depositAccount` por edificio.

## 4. Regla "vecino con deuda no puede reservar" (reservation-service)

- `POST /api/v1/reservations` hecho por un residente responde **409** si el departamento de la reserva tiene cuotas vencidas, con el mensaje: `"Tienes cuotas vencidas por S/ X. Regulariza tu pago para reservar."`
- **Qué cuenta como deuda:** cuotas PENDING o PARTIAL, con vencimiento anterior a hoy y saldo mayor que 0, sin contar los cobros de reservas.
- Si payment-service no responde (o rechaza la clave interna), la reserva se bloquea con **503**.
- El ADMIN puede reservar aunque haya deuda.

**Qué debe hacer la app móvil:**
- Mostrar el `message` del 409 o del 503 tal cual; ya está pensado para el usuario.
- **Opcional:** para desactivar el botón "Reservar" de antemano, consultar `GET /api/v1/payments/fees?unitId={unitId}` y aplicar la misma regla en el cliente (`status` PENDING o PARTIAL, `overdue == true`, `type != RESERVATION`, `balance > 0`). El endpoint `.../internal/units/{id}/debt-status` es **solo entre servicios** (usa `X-Service-Key`) y la app no debe llamarlo.

## 5. Fase 2 (no implementado): reembolsos

- `POST /api/v1/payments/{id}/refund`, solo para el ADMIN.
- Llama a `POST /v2/refunds` de Culqi (`charge_id`, `amount`, `reason`).
- Si Culqi lo aprueba, en una sola transacción: anula el pago, devuelve el saldo a la cuota y anula el recibo.
- Normalmente la comisión no se devuelve; está por confirmar.

## 6. Probar en local

Variables:
- En `../.env` (compartido): `JWT_SECRET`, `DB_*`, `SERVICE_KEY`.
- En `payment-service/.env` (local, no versionado): `CULQI_SECRET_KEY`, `CULQI_PUBLIC_KEY`.
- Ver `.env.example`.

**Con la pasarela simulada:**
```
PAYMENT_GATEWAY_PROVIDER=simulated SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```
- El perfil `local` crea cuentas de depósito de ejemplo para los edificios 1, 2 y 3. Se cambian con `DEMO_DEPOSIT_BUILDING_IDS`.
- Tokens de prueba:

| Token | Resultado |
|---|---|
| `sim_4111111111111111` | Aprobado |
| `sim_4000040000000008` | Fondos insuficientes |
| `sim_4000020000000000` / `sim_4000030000000009` | Tarjeta no permitida |
| `sim_5400020000000003` | CVV incorrecto |

**Con Culqi en modo test:**
- Usa `PAYMENT_GATEWAY_PROVIDER=culqi` con llaves `sk_test_` y `pk_test_`.
- Tokeniza 4111 1111 1111 1111 (CVV 123, cualquier fecha futura) con la `pk_test` y envía el `tkn_test_...` a `/online`.
- Prueba directa del adaptador contra el sandbox (no corre en el build normal):
  ```
  set -a; . ./.env; set +a; CULQI_SANDBOX_IT=true ./mvnw test -Dtest=CulqiSandboxTest
  ```
