# A worker in Python

`worker.py` charges a card for each job of type `charge-card`. It has no Zeebe client: it reads jobs from Redis and answers them to the orchestrator. `start.py` deploys the process and starts one instance.

You need Python 3.11 or newer and the running stack (`make dev`, see [Try it](../../README.md#try-it)).

1. **Create two tokens** in the UI under **Access**: one with the role Worker, one with the role Operator. Each is shown only once.

2. **Install the client** from this folder:

   ```bash
   cd examples/python-worker
   python -m venv .venv && . .venv/bin/activate
   pip install "../../clients/python[redis]"
   ```

3. **Start the worker.** The password is `REDIS_PASSWORD` in `deploy/compose/.env`.

   ```bash
   export ZEEBE_ORCH_URL=http://localhost:28080
   export REDIS_URI=redis://:<password>@localhost:26379
   ZEEBE_ORCH_TOKEN=<worker token> python worker.py
   ```

4. **Start a process** in a second terminal:

   ```bash
   . .venv/bin/activate
   export ZEEBE_ORCH_URL=http://localhost:28080
   ZEEBE_ORCH_TOKEN=<operator token> python start.py
   ```

   It prints the variables of the finished process, with the receipt from the worker.

The job is now under **Jobs** in the UI, with a link to its trace. The process is in Operate at http://localhost:28088/operate.

**See the protection from repeated runs:** put `time.sleep(60)` into the `charge` step, start another process, and end the worker with `kill -9` while it sleeps. After about 6 minutes (lease and grace period), the job shows up as held and asks for your decision, instead of charging the card again.

[The Python client](../../clients/python/README.md) describes everything else.
