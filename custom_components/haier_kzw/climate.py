"""Climate entity for a Haier SmartAir2 AC behind a KZW-W002 dongle."""
from __future__ import annotations

from homeassistant.components.climate import (
    ClimateEntity,
    ClimateEntityFeature,
    HVACMode,
)
from homeassistant.const import ATTR_TEMPERATURE, UnitOfTemperature
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.device_registry import DeviceInfo
from homeassistant.helpers.update_coordinator import CoordinatorEntity

from . import HaierCoordinator
from .protocol import HaierError

DOMAIN = "haier_kzw"

# dongle mode code <-> HA HVAC mode
TO_HA = {"auto": HVACMode.HEAT_COOL, "cool": HVACMode.COOL, "heat": HVACMode.HEAT,
         "fan_only": HVACMode.FAN_ONLY, "dry": HVACMode.DRY}
FROM_HA = {v: k for k, v in TO_HA.items()}


async def async_setup_entry(hass, entry, async_add_entities) -> None:
    async_add_entities([HaierClimate(entry.runtime_data)])


class HaierClimate(CoordinatorEntity[HaierCoordinator], ClimateEntity):
    _attr_has_entity_name = True
    _attr_name = None
    _attr_translation_key = "klima"
    _attr_temperature_unit = UnitOfTemperature.CELSIUS
    _attr_target_temperature_step = 1
    _attr_min_temp = 16
    _attr_max_temp = 30
    _attr_hvac_modes = [HVACMode.OFF, HVACMode.HEAT_COOL, HVACMode.COOL, HVACMode.HEAT,
                        HVACMode.FAN_ONLY, HVACMode.DRY]
    _attr_fan_modes = ["auto", "low", "medium", "high"]
    _attr_swing_modes = ["off", "vertical", "max_down"]
    _attr_supported_features = (
        ClimateEntityFeature.TARGET_TEMPERATURE
        | ClimateEntityFeature.FAN_MODE
        | ClimateEntityFeature.SWING_MODE
        | ClimateEntityFeature.TURN_ON
        | ClimateEntityFeature.TURN_OFF
    )

    def __init__(self, coordinator: HaierCoordinator) -> None:
        super().__init__(coordinator)
        mac = coordinator.data.mac
        self._attr_unique_id = f"haier_kzw_{mac}"
        self._attr_device_info = DeviceInfo(
            identifiers={(DOMAIN, mac)},
            name="Haier AC",
            manufacturer="Haier",
            model="SmartAir2 via KZW-W002 Wi-Fi dongle",
        )

    @property
    def hvac_mode(self) -> HVACMode:
        s = self.coordinator.data
        return TO_HA.get(s.mode, HVACMode.HEAT_COOL) if s.power else HVACMode.OFF

    @property
    def current_temperature(self) -> float:
        return self.coordinator.data.room_temperature

    @property
    def target_temperature(self) -> float:
        return self.coordinator.data.target_temperature

    @property
    def fan_mode(self) -> str:
        return self.coordinator.data.fan

    @property
    def swing_mode(self) -> str:
        return self.coordinator.data.swing

    async def _run(self, coro) -> None:
        try:
            state = await coro
        except HaierError as err:
            raise HomeAssistantError(f"Klima: {err}") from err
        self.coordinator.async_set_updated_data(state)

    async def async_set_hvac_mode(self, hvac_mode: HVACMode) -> None:
        m = self.coordinator.module
        if hvac_mode == HVACMode.OFF:
            await self._run(m.power_off())
        else:
            await self._run(m.control(mode=FROM_HA[hvac_mode]))

    async def async_turn_on(self) -> None:
        await self._run(self.coordinator.module.power_on())

    async def async_turn_off(self) -> None:
        await self._run(self.coordinator.module.power_off())

    async def async_set_fan_mode(self, fan_mode: str) -> None:
        await self._run(self.coordinator.module.control(fan=fan_mode))

    async def async_set_swing_mode(self, swing_mode: str) -> None:
        await self._run(self.coordinator.module.control(swing=swing_mode))

    async def async_set_temperature(self, **kwargs) -> None:
        if (t := kwargs.get(ATTR_TEMPERATURE)) is not None:
            await self._run(self.coordinator.module.control(temperature=t))
