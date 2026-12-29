# An order, from the check to the delivery

A process as they look in real projects, with six workers in three languages. It shows how error events, a called process, a list of items and a message work through zeebe-orch.

```mermaid
flowchart LR
    check[Check order] --> large{Large?}
    large -- yes --> approve[/A person approves/] --> both
    large -- no --> both((+))
    both --> reserve[Reserve each item]
    both --> pay[[Payment:<br>charge card, store receipt]]
    reserve --> done{Paid and<br>reserved?}
    pay --> done
    done -- yes --> confirm[Write letter] --> wait([Wait for the delivery])
    done -- no --> undo[Undo order]
```

| Job type | Worker | Written in |
|---|---|---|
| `order-check`, `payment-charge`, `payment-receipt`, `order-undo` | [`worker.py`](worker.py), a program of its own | Python |
| `item-reserve` | [`item-reserve.js`](item-reserve.js), runs inside zeebe-orch | JavaScript with `date-fns` |
| `order-confirm` | [`order-confirm.scala`](order-confirm.scala), runs inside zeebe-orch | Scala |

[`shop.py`](shop.py) stands for the bank, the archive and the shop. It counts every call, so a card that is charged twice can't go unnoticed.

## Run it

```bash
make dev                               # in the main folder, if it doesn't run yet
python3 examples/order/run.py          # needs Python 3.12 and Docker, no libraries
```

The script deploys both processes and all workers. Then it sends one order of each kind and 30 at once, and checks how each ends. It takes less than a minute. `--many 200` sends more orders. The processes stay, so you can look at them in [Operate](http://localhost:28088/operate).

The same files run in the project's tests, in `OrderProcessIT`. There, each language gets its jobs through another broker.

## Worth copying

- **The charge runs in `job.once(…)`.** Its result is stored, so the card isn't charged again if the job has to run again.
- **Charging and storing the receipt are two jobs.** The archive is busy at the first try, so that job fails and runs again. The charge isn't touched by it.
- **A timeout at the bank throws `OutcomeUnknownError`.** Nobody knows whether the money moved, so the job waits for a person.
- **Errors bring their code and message as variables.** Zeebe 8.10 gives an error event only the variables of the error. It ignores `zeebe:errorCodeVariable` and `zeebe:errorMessageVariable` in the BPMN.
- **Each service task has its own error event,** so the process says which step went wrong and what follows.
