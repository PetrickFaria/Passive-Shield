"""Exercise the shield HUD using a real client on an isolated dedicated server."""
import contextlib
import os
from pathlib import Path
import secrets
import signal
import socket
import struct
import subprocess
import time

from PIL import ImageGrab

ROOT = Path("run-smoke")
SERVER = ROOT / "server"
CLIENT = ROOT / "client"
SCREENSHOTS = ROOT / "screenshots"
PLAYER = "ShieldTester"
PORT = 25575
PROTECTION_BLUE = (54, 157, 245)
BORDER = (16, 20, 29)
ITEMS = [
    "minecraft:shield",
    "passiveshield:iron_shield",
    "passiveshield:gold_shield",
    "passiveshield:emerald_shield",
    "passiveshield:diamond_shield",
    "passiveshield:netherite_shield",
]


class Console:
    def __init__(self, password):
        self.connection = socket.create_connection(("127.0.0.1", PORT), timeout=3)
        try:
            self.connection.settimeout(5)
            self.send(3, password)
        except BaseException:
            self.connection.close()
            raise

    def send(self, message_type, message):
        body = struct.pack("<ii", 1, message_type) + message.encode() + b"\0\0"
        self.connection.sendall(struct.pack("<i", len(body)) + body)
        length, = struct.unpack("<i", self.read(4))
        response = self.read(length)
        request_id, _ = struct.unpack("<ii", response[:8])
        if request_id != 1:
            raise RuntimeError("RCON rejected authentication or mismatched the request")
        return response[8:-2].decode()

    def read(self, size):
        result = bytearray()
        while len(result) < size:
            fragment = self.connection.recv(size - len(result))
            if not fragment:
                raise ConnectionError("RCON disconnected")
            result.extend(fragment)
        return result

    def command(self, command):
        return self.send(2, command).strip()


@contextlib.contextmanager
def gradle(task, output):
    with output.open("w") as log:
        process = subprocess.Popen(
            ["./gradlew", "--no-daemon", "-PclientSmoke", task],
            stdout=log, stderr=subprocess.STDOUT, start_new_session=True,
        )
        try:
            yield process
        finally:
            if process.poll() is None:
                os.killpg(process.pid, signal.SIGTERM)
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    os.killpg(process.pid, signal.SIGKILL)
                    process.wait()


def wait_for(description, check, process, seconds):
    timeout = time.monotonic() + seconds
    while time.monotonic() < timeout:
        if process.poll() is not None:
            raise RuntimeError(f"Minecraft exited ({process.returncode}) while waiting for {description}")
        result = check()
        if result:
            return result
        time.sleep(0.5)
    raise TimeoutError(f"Timed out waiting for {description}")


def open_console(password):
    try:
        return Console(password)
    except OSError:
        return None


def shield_bar(image):
    """Find the blue fill below the dark top border at GUI scale 2."""
    pixels = image.convert("RGB")
    width, height = pixels.size
    for x in range(width // 2 - 105, width // 2 - 65):
        for y in range(height - 210, height - 110):
            if (pixels.getpixel((x, y)) == PROTECTION_BLUE
                    and pixels.getpixel((x + 165, y)) == PROTECTION_BLUE
                    and pixels.getpixel((x, y - 6)) == BORDER):
                return True
    return False


def main():
    for directory in (SERVER, CLIENT, SCREENSHOTS):
        directory.mkdir(parents=True, exist_ok=True)
    password = secrets.token_hex(16)
    (SERVER / "eula.txt").write_text("eula=true\n")
    settings = {
        "server-ip": "127.0.0.1", "server-port": "25565", "enable-rcon": "true",
        "rcon.port": str(PORT), "rcon.password": password, "online-mode": "false",
        "spawn-protection": "0", "view-distance": "3", "simulation-distance": "3",
        "level-type": "minecraft:flat", "difficulty": "peaceful", "max-tick-time": "120000",
    }
    (SERVER / "server.properties").write_text("".join(f"{key}={value}\n" for key, value in settings.items()))
    (CLIENT / "options.txt").write_text(
        "version:3120\nguiScale:2\nfullscreen:true\npauseOnLostFocus:false\n"
        "renderDistance:3\nsimulationDistance:3\nshowSubtitles:false\n"
    )
    server_log = ROOT / "dedicated.log"
    client_log = ROOT / "client.log"
    try:
        with gradle("runServer", server_log) as server:
            console = wait_for("the dedicated server's local console", lambda: open_console(password), server, 180)
            with contextlib.closing(console.connection), gradle("runClient", client_log) as client:
                wait_for("the Forge client joining the server",
                         lambda: PLAYER in console.command("list"), client, 360)
                console.command("gamerule doDaylightCycle false")
                console.command("time set noon")
                console.command(f"execute at {PLAYER} run tp {PLAYER} ~ ~ ~ 0 0")
                console.command(f"item replace entity {PLAYER} armor.chest with minecraft:iron_chestplate")
                previous_icon = None
                for item in ITEMS:
                    response = console.command(f"item replace entity {PLAYER} weapon.offhand with {item}")
                    if "Replaced" not in response:
                        raise RuntimeError(f"Could not equip {item}: {response}")

                    time.sleep(1)

                    def screenshot_with_shield():
                        image = ImageGrab.grab()
                        return image if shield_bar(image) else None

                    image = wait_for(f"the filled {item} HUD on the client", screenshot_with_shield, client, 30)
                    width, height = image.size
                    center = width // 2
                    icon = image.convert("RGB").crop((center - 234, height - 38, center - 202, height - 6))
                    colors = list(icon.getdata())
                    if sum(r > 120 and b > 120 and g < 30 and abs(r - b) < 30 for r, g, b in colors) > 10:
                        raise RuntimeError(f"{item} displayed a missing-texture pattern")
                    if previous_icon and sum(a != b for a, b in zip(colors, previous_icon)) < 50:
                        raise RuntimeError(f"{item} did not show a distinct off-hand icon")
                    previous_icon = colors
                    image.save(SCREENSHOTS / f"{item.split(':')[1]}.png")
                console.command(f"item replace entity {PLAYER} weapon.offhand with minecraft:air")
                wait_for("the HUD to disappear after unequip", lambda: not shield_bar(ImageGrab.grab()), client, 10)
                ImageGrab.grab().save(SCREENSHOTS / "unequipped.png")
    except Exception:
        for report in (server_log, client_log):
            if report.exists():
                print(f"--- {report} ---")
                print("\n".join(report.read_text(errors="replace").splitlines()[-100:]))
        raise
    print("::notice title=Forge client and dedicated server::"
          "Six filled HUDs and distinct item icons rendered. The HUD disappeared after unequip.")


if __name__ == "__main__":
    main()
