# Product / Reservation Locking Protocol

Status: binding design rule for all product and reservation write paths.

This document is a cross-module constraint. It describes locks and transaction
boundaries that must be implemented by the future product write services and the
future reservation module. Stage 0 only reads data and does not perform these
writes.

## Mandatory lock order

All transactions that touch more than one of these tables must acquire locks in
this order:

```text
products
    ↓
reservations
    ↓
cancellation_requests
    ↓
other dependent records
```

No module may lock `reservations` first and then `products`. No module may lock
`cancellation_requests` before its reservation and product.

When a transaction touches multiple products or reservations:

- products are locked in ascending `products.id` order;
- reservations are locked in ascending `reservations.id` order;
- cancellation requests are locked in ascending `cancellation_requests.id` order.

This ordering is the project-wide deadlock-avoidance rule, not an optional
implementation detail.

## Lock ownership by operation

### Product-side operations

The following operations must start by locking the product row with a current
locking read (`SELECT ... FOR UPDATE` equivalent):

- product edit;
- product publish;
- product delist;
- administrator force-delist;
- image upload, deletion, replacement or cover change;
- product audit approval/rejection.

The product row lock serializes every change that can affect public availability.
After acquiring it, the service must perform a current read of active
reservations. It must not rely on a snapshot taken before the lock.

### Buyer creates a reservation

1. Lock the `products` row.
2. Verify audit and listing state.
3. Verify seller and category state as required by the write rules.
4. Perform a current read for an existing reservation whose
   `active_product_id` equals the product.
5. Insert the reservation.
6. Commit.

The insert must occur after the product row is locked. The unique index on
`reservations.active_product_id` is the final database guard; it is not a
substitute for the product row lock.

### Reservation state operations

The following operations first resolve the reservation's product id using a
non-locking lookup, then:

1. lock the `products` row;
2. lock the `reservations` row;
3. for cancellation/platform-review work, lock the relevant
   `cancellation_requests` row last;
4. validate the current state;
5. update the reservation and any dependent record;
6. commit.

This applies to:

- seller accepts reservation;
- seller rejects reservation;
- reservation cancellation/confirmation;
- platform intervention;
- reservation completion.

Do not lock the reservation before the product. Do not update the reservation
while holding the reservation lock but not the product lock.

## Product delist / edit versus reservation creation

The product row is the mutex:

- If delist wins, the buyer's subsequent reservation attempt sees that the
  product is no longer `LISTED` and must fail.
- If reservation creation wins, delist sees an active reservation and must fail
  without changing `listing_status`.

Product edits are allowed only when the product is not publicly listed. This is
why an edit and a new reservation cannot both succeed on a listed product:
reservation creation requires `LISTED`, while editing a `LISTED` product is
rejected and requires an explicit delist first.

## Image changes versus reservation creation

Image upload, deletion, replacement and cover changes all lock the product row
and are rejected while the product is `LISTED` or has an active reservation.
They therefore cannot race a new active reservation into a valid product state.

## Completion and SOLD

Reservation completion must be one database transaction:

1. lock the product row;
2. lock the reservation row;
3. validate that completion is allowed;
4. update the reservation to `COMPLETED` and set `closed_at`;
5. update the product `listing_status` to `SOLD`;
6. write both audit records;
7. commit.

Neither step may be deferred to a scheduler or a later request. If any statement
fails, both the reservation and product updates roll back. This is a
cross-module constraint: the product module cannot enforce it when the
reservation module writes independently.

## Active reservation uniqueness

`reservations.active_product_id` is a stored generated column. It equals
`product_id` only for:

- `PENDING`
- `ACCEPTED`
- `CANCEL_PENDING`
- `PLATFORM_REVIEW`

The unique index on this column ensures that a product cannot have two active
reservations at the same time. It does **not**:

- check audit or listing status;
- prevent a product delist;
- make an edit safe;
- set a product to SOLD;
- provide idempotency;
- replace an explicit product row lock;
- enforce the lock order.

## Corrupt-data guard

A database invariant that is not expressible in the current schema is:

```text
reservation COMPLETED + product LISTED
```

A completed reservation should correspond to a SOLD product. If such a product
is still `LISTED`, the public read path must exclude it. Public list, detail and
image access all apply this guard. The read path must not repair the data and
must not silently update the product to SOLD.

## Deadlocks, lock wait timeouts and retries

- MySQL/InnoDB deadlocks and lock wait timeouts must roll back the **entire**
  transaction.
- A retry must start a new transaction from the beginning, including acquiring
  locks again.
- Never continue inside a failed transaction or retry a partial operation.
- Retry only transient database conflicts (for example deadlock or lock wait
  timeout), with a small bounded number of attempts and a short random backoff.
- Do not retry business validation failures (400/403/404/409 family).
- Keep transactions short. Do not perform network calls, remote object-storage
  operations or long file processing while holding product/reservation locks.
- Local final file moves should be short and occur in a controlled compensation
  sequence, never as a substitute for a database transaction.

Natural uniqueness constraints should be used where available:

- `product_audits(product_id, audit_round)` prevents duplicate audit rounds;
- `reservations.active_product_id` prevents duplicate active reservations;
- `product_images(product_id, object_key)` prevents duplicate object keys;
- `product_images(product_id, sort_order)` prevents duplicate order;
- `product_images.cover_product_id` prevents two covers.

Product creation has no general idempotency key in the current schema. A retry
after an unknown commit can create a second product; this limitation must be
handled at the application/API level or accepted explicitly.

Image uploads should use a client request id in the object key so an identical
retry resolves to the same object key and the unique index prevents duplicate
rows. A different file under the same request id must be rejected.

## Scope reminder

Stage 0 implements none of the write operations above. This document exists so
the next product and reservation implementation uses one protocol rather than
two incompatible ones.