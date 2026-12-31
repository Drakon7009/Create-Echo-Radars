-- Place a CC:Tweaked computer next to a sonar, keeping the emitter clear.
local sonar = assert(peripheral.find("echo_sonar"), "Connect a sonar first")
local status = sonar.getStatus()
print(status.type .. " / " .. status.state)
print("Range: " .. sonar.getSettings().range .. " m")
if status.state ~= "ready" then return end

if status.type == "echo_sounder" then
    local depth, reason = sonar.getDepth()
    print(depth and ("Depth: %.1f m"):format(depth) or reason)
end

local ping, reason = sonar.getLastPing(4)
if not ping then print(reason) return end
print(("Ping %d, %d echoes"):format(ping.epoch, ping.total))
for _, echo in ipairs(ping.samples) do
    print(("%+.1f deg  %.1f m  %.0f%%"):format(
        echo.bearing, echo.distance, echo.intensity * 100))
end
