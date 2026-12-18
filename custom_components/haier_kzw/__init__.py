"""Haier SmartAir2: local control through the stock KZW-W002 Wi-Fi dongle."""
from __future__ import annotations

import logging
from datetime import timedelta

from homeassistant.config_entries import ConfigEntry
from homeassistant.const import CONF_HOST, Platform
from homeassistant.core import HomeAssistant
from homeassistant.helpers.update_coordinator import DataUpdateCoordinator, UpdateFailed

from .protocol import HaierError, HaierModule, HaierState

_LOGGER = logging.getLogger(__name__)
PLATFORMS = [Platform.CLIMATE]


class HaierCoordinator(DataUpdateCoordinator[HaierState]):
    def __init__(self, hass: HomeAssistant, entry: ConfigEntry) -> None:
        super().__init__(hass, _LOGGER, config_entry=entry, name="haier_kzw",
                         update_interval=timedelta(seconds=30))
        self.module = HaierModule(entry.data[CONF_HOST])

    async def _async_update_data(self) -> HaierState:
        try:
            return await self.module.status()
        except HaierError as err:
            raise UpdateFailed(str(err)) from err


async def async_setup_entry(hass: HomeAssistant, entry: ConfigEntry) -> bool:
    coordinator = HaierCoordinator(hass, entry)
    await coordinator.async_config_entry_first_refresh()
    entry.runtime_data = coordinator
    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    return True


async def async_unload_entry(hass: HomeAssistant, entry: ConfigEntry) -> bool:
    return await hass.config_entries.async_unload_platforms(entry, PLATFORMS)
