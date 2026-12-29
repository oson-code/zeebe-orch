"""JSON as Camunda expects it."""

import json
from dataclasses import asdict, is_dataclass
from datetime import date
from decimal import Decimal
from functools import singledispatch
from typing import Any
from uuid import UUID


def encode(value: Any) -> bytes:
    """Raises TypeError or ValueError for what JSON cannot hold."""
    return json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":"), default=_plain).encode()


@singledispatch
def _plain(value: Any) -> Any:
    if is_dataclass(value) and not isinstance(value, type):
        return asdict(value)
    raise TypeError(f"{type(value).__name__} cannot be sent as JSON")


@_plain.register
def _(value: Decimal) -> int | float:
    if value == value.to_integral_value():
        return int(value)
    number = float(value)
    if Decimal(repr(number)) != value:
        raise TypeError("a Decimal has too many digits for a JSON number; send it as text")
    return number


@_plain.register
def _(value: date) -> str:
    # a datetime is a date too
    return value.isoformat()


@_plain.register
def _(value: UUID) -> str:
    return str(value)


@_plain.register(set)
@_plain.register(frozenset)
def _(value: Any) -> list[Any]:
    return sorted(value)
