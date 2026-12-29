"""Repeats calls that got no answer. The orchestrator recognises repeated lease calls, so repeating them is safe."""

import logging
import random
import time
from collections.abc import Callable
from typing import TypeVar

from .exceptions import UnreachableError

T = TypeVar("T")

_log = logging.getLogger(__name__)
_FIRST_PAUSE = 0.2
_LONGEST_PAUSE = 15.0


def patiently(what: str, worthwhile: Callable[[], bool], call: Callable[[], T], sleep: Callable[[float], None] = time.sleep) -> T:
    """
    Calls until there is an answer.

    worthwhile: asked before every repetition. When it says no, the last UnreachableError is raised.
    """
    pause = _FIRST_PAUSE
    while True:
        try:
            return call()
        except UnreachableError as e:
            if not worthwhile():
                raise
            _log.warning("no answer from the orchestrator, will try again: call=%s, pause=%.1fs, reason=%s", what, pause, e)
        sleep(pause / 2 + random.uniform(0, pause / 2))
        pause = min(_LONGEST_PAUSE, pause * 2)
