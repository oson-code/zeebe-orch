"""The brokers that jobs arrive through. The library of each is only loaded when it is used."""

from collections.abc import Mapping
from importlib import import_module
from typing import Any

from ..exceptions import MissingBrokerError
from ._base import Broker, Channel, MessageHandler, Slots, Subscription

__all__ = ["Broker", "Channel", "MessageHandler", "Slots", "Subscription", "connect"]

_BROKERS = {
    "redis": ("._redis", "RedisBroker"),
    "kafka": ("._kafka", "KafkaBroker"),
    "rabbitmq": ("._rabbitmq", "RabbitMqBroker"),
    "activemq": ("._activemq", "ActiveMqBroker"),
}


def connect(transport: str, uri: str, options: Mapping[str, Any]) -> Broker:
    """Raises MissingBrokerError when the broker is unknown or its library is not installed."""
    if transport not in _BROKERS:
        raise MissingBrokerError(f"there is no support for {transport} yet")
    module, name = _BROKERS[transport]
    try:
        broker: Broker = getattr(import_module(module, __name__), name)(uri, options)
    except ImportError as e:
        raise MissingBrokerError(f'the library for {transport} is missing: pip install "zeebe-orch[{transport}]"') from e
    return broker
