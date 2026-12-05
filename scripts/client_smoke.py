"""Exercise the shield HUD using a real client on an isolated dedicated server."""
import contextlib
import os
from pathlib import Path
import re
import secrets
import shlex
import shutil
import signal
import socket
import struct
import subprocess
import tempfile
import traceback
import time
from xml.etree import ElementTree

from PIL import Image, ImageChops, ImageDraw, ImageGrab

ROOT = Path("run-smoke")
SERVER = ROOT / "server"
CLIENT = ROOT / "client"
OBSERVER_CLIENT = ROOT / "observer"
SINGLEPLAYER_CLIENT = ROOT / "singleplayer"
SCREENSHOTS = ROOT / "screenshots"
PLAYER = "ShieldTester"
OBSERVER = "ShieldObserver"
PORT = 25575
PROTECTION_BLUE = (54, 157, 245)
BORDER = (16, 20, 29)
EMPTY_FILL = (23, 38, 56)
STAGE_FILL = {"partial": (39, 105, 165), "waiting": (69, 128, 184),
              "depleted": EMPTY_FILL, "regenerating": (50, 136, 222), "full": PROTECTION_BLUE}
MATERIAL_BORDER = {
    "minecraft:shield": (148, 100, 59),
    "passiveshield:stone_shield": (119, 119, 119),
    "passiveshield:iron_shield": (184, 193, 201),
    "passiveshield:gold_shield": (233, 184, 36),
    "passiveshield:emerald_shield": (21, 155, 73),
    "passiveshield:diamond_shield": (37, 199, 201),
    "passiveshield:netherite_shield": (81, 67, 78),
}
ITEMS = [
    "minecraft:shield",
    "passiveshield:stone_shield",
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


def launch_settings(role):
    project = str(Path.cwd())
    for path in Path(".idea/runConfigurations").glob("*.xml"):
        configuration = ElementTree.parse(path).find("configuration")
        if configuration is None:
            continue
        options = {node.attrib["name"]: node.attrib["value"] for node in configuration.findall("option")}
        working_dir = options.get("WORKING_DIRECTORY", "").replace("$PROJECT_DIR$", project)
        if Path(working_dir) != (ROOT / role).resolve():
            continue
        environment = {node.attrib["name"]: node.attrib["value"].replace("$PROJECT_DIR$", project)
                       for node in configuration.findall("envs/env")}
        vm_args = shlex.split(options["VM_PARAMETERS"].replace("$PROJECT_DIR$", project))
        args = shlex.split(options["PROGRAM_PARAMETERS"].replace("$PROJECT_DIR$", project))
        classpath = Path(f"build/smoke/{role}.classpath").read_text().strip()
        return vm_args, classpath, options["MAIN_CLASS_NAME"], args, environment
    raise RuntimeError(f"Forge did not generate the {role} launch configuration")


@contextlib.contextmanager
def minecraft(role, output, observer=False, singleplayer=False):
    vm_args, classpath, main_class, args, environment = launch_settings(role)
    directory = ROOT / role
    if observer:
        args[args.index("--username") + 1] = OBSERVER
        directory = OBSERVER_CLIENT
    if singleplayer:
        for option in ("--server", "--port"):
            index = args.index(option)
            del args[index:index + 2]
        directory = SINGLEPLAYER_CLIENT
    java = Path(os.environ["JAVA_HOME"]) / "bin/java"
    command = [str(java), *vm_args, "-cp", classpath, main_class, *args]
    if observer:
        command = ["xvfb-run", "-a", "-s", "-screen 0 1280x720x24", *command]
    with output.open("w") as log:
        process = subprocess.Popen(
            command,
            stdout=log, stderr=subprocess.STDOUT, start_new_session=True,
            cwd=directory, env={**os.environ, **environment},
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


def wait_for(description, check, process, seconds, interval=0.5):
    timeout = time.monotonic() + seconds
    while time.monotonic() < timeout:
        if process.poll() is not None:
            raise RuntimeError(f"Minecraft exited ({process.returncode}) while waiting for {description}")
        result = check()
        if result:
            return result
        time.sleep(interval)
    raise TimeoutError(f"Timed out waiting for {description}")


def open_console(password):
    try:
        return Console(password)
    except OSError:
        return None


def shield_bar(image, scale=2):
    """Find the blue fill below the dark top border at the selected GUI scale."""
    pixels = image.convert("RGB")
    width, height = pixels.size
    for x in range(width // 2 - 52 * scale, width // 2 - 33 * scale):
        for y in range(height - 105 * scale, height - 55 * scale):
            if (pixels.getpixel((x, y)) == PROTECTION_BLUE
                    and pixels.getpixel((x + 81 * scale, y)) == PROTECTION_BLUE
                    and pixels.getpixel((x, y - 3 * scale)) == BORDER):
                return True
    return False


def material_hud(image, scale):
    """Sample the actual HUD while checking its existing centered 90-by-6 outline."""
    pixels = image.convert("RGB")
    width, height = pixels.size
    top = height - 80 * scale
    center = width // 2
    if any(pixels.getpixel((center, top + row)) != BORDER for row in (0, 6 * scale - 1)):
        return None
    left = center
    right = center
    while left > 0 and pixels.getpixel((left - 1, top)) == BORDER:
        left -= 1
    while right + 1 < width and pixels.getpixel((right + 1, top)) == BORDER:
        right += 1
    # Minecraft rounds the scaled viewport width up at non-integral sizes.
    if abs(right - left + 1 - 90 * scale) > 2 or abs((left + right) / 2 - center) > 2:
        return None
    for row in range(top, top + 6 * scale):
        if pixels.getpixel((left, row)) != BORDER or pixels.getpixel((right, row)) != BORDER:
            return None
    inside = left + 3 * scale
    fill_row = top + 3 * scale
    return (pixels.getpixel((left + scale + scale // 2, fill_row)), pixels.getpixel((inside, fill_row)),
            pixels.getpixel((right - 3 * scale, fill_row)))


def expect_material(client, item, stage, description, scale=2, interval=0.5, timeout=32):
    expected = (MATERIAL_BORDER[item], STAGE_FILL[stage], PROTECTION_BLUE if stage == "full" else EMPTY_FILL)

    def capture():
        image = ImageGrab.grab()
        return image if material_hud(image, scale) == expected else None

    return wait_for(description, capture, client, timeout, interval)


def check_inventory_sprites(console, client):
    for slot, item in enumerate(ITEMS):
        response = console.command(f"item replace entity {PLAYER} hotbar.{slot} with {item}")
        if "Replaced" not in response:
            raise RuntimeError(f"Could not fill inventory slot {slot}: {response}")
    for slot in (7, 8):
        console.command(f"item replace entity {PLAYER} hotbar.{slot} with minecraft:air")

    request = CLIENT / "check-shield-sprites"
    ready = CLIENT / "shield-inventory-ready"
    request.touch()
    try:
        wait_for("the texture comparison and inventory to open", ready.exists, client, 20)
        left, top = (int(value) for value in ready.read_text().split(","))
        x, y = 2 * (left + 8), 2 * (top + 142)

        def captured_inventory():
            frame = ImageGrab.grab().convert("RGB")
            slots = [frame.crop((x + 36*i, y, x + 36*i + 32, y + 32)) for i in range(9)]
            if slots[7].tobytes() != slots[8].tobytes():
                return None
            boxes = [ImageChops.difference(icon, slots[8]).getbbox() for icon in slots[:7]]
            if any(box is None or box[2] - box[0] >= 32 or box[3] - box[1] >= 32 for box in boxes):
                return None
            if any(abs(a - b) > 1 for box in boxes for a, b in zip(box, boxes[0])):
                raise RuntimeError(f"Shield inventory icon bounds diverged from wood: {boxes}")
            if len({icon.tobytes() for icon in slots[:7]}) != 7:
                raise RuntimeError("Inventory icons must have seven distinct material treatments")
            return frame

        frame = wait_for("seven inventory shield icons", captured_inventory, client, 12)
        frame.save(SCREENSHOTS / "shield-inventory.png")
        for tier in range(len(ITEMS)):
            frame.crop((x+36*tier, y, x+36*tier+32, y+32)).save(SCREENSHOTS / f"inventory-tier-{tier+1}.png")
        strip = frame.crop((x-4, y-4, x+36*7, y+36))
        strip.resize((strip.width*3, strip.height*3), Image.Resampling.NEAREST).save(
            SCREENSHOTS / "shield-sprites-comparison.png")
    finally:
        request.unlink(missing_ok=True)
    wait_for("shield inventory to close", lambda: not ready.exists(), client, 10)
    print("::notice title=Shield sprite comparison::Each custom GUI texture preserved 64×64 dimensions and "
          "all non-wood RGBA texels, recoloring exactly 392 opaque wood texels across six shades. "
          "Seven distinct, equally sized inventory icons were captured. "
          "The 3D model selected the same texture in every item transform, including the enchantment pass.")


def check_combat_colors(console, client):
    wood = "minecraft:shield"
    iron = "passiveshield:iron_shield"
    console.command(f"item replace entity {PLAYER} weapon.offhand with {wood}")
    expect_material(client, wood, "full", "wood border after switching from netherite")
    console.command("gamerule doFireTick false")
    console.command(f"execute at {PLAYER} run setblock ~ ~ ~ minecraft:fire")
    for stage in ("partial", "waiting", "depleted"):
        frame = expect_material(client, wood, stage, f"wood border during {stage}", interval=0.04)
        frame.save(SCREENSHOTS / f"hud-wood-{stage}.png")
    console.command(f"execute at {PLAYER} run setblock ~ ~ ~ minecraft:air")
    console.command(f"effect give {PLAYER} minecraft:fire_resistance 40 0 true")
    console.command(f"item replace entity {PLAYER} weapon.offhand with {iron}")
    frame = expect_material(client, iron, "depleted", "immediate iron border on the empty bar")
    frame.save(SCREENSHOTS / "hud-iron-depleted.png")
    if charge(console) != 0:
        raise RuntimeError("Switching the shield restored protection during the depleted cooldown")
    frame = expect_material(client, iron, "regenerating", "iron border during blue regeneration")
    frame.save(SCREENSHOTS / "hud-iron-regenerating.png")
    expect_material(client, iron, "full", "the recharged iron shield")
    console.command(f"effect clear {PLAYER} minecraft:fire_resistance")


def singleplayer_checks():
    shutil.copytree(SERVER / "world", SINGLEPLAYER_CLIENT / "saves" / "shield-hud")
    configure_client(2, SINGLEPLAYER_CLIENT)
    (SINGLEPLAYER_CLIENT / "check-singleplayer-hud").touch()
    with minecraft("client", ROOT / "singleplayer.log", singleplayer=True) as client:
        frame = expect_material(client, "minecraft:shield", "full", "wood HUD in singleplayer", timeout=150)
        frame.save(SCREENSHOTS / "hud-singleplayer-wood.png")
        (SINGLEPLAYER_CLIENT / "switch-client-shield").touch()
        frame = expect_material(client, "passiveshield:gold_shield", "full", "gold HUD with the prior tier snapshot")
        frame.save(SCREENSHOTS / "hud-singleplayer-gold.png")
    print("::notice title=Singleplayer shield HUD::Wood and gold frames rendered on the integrated server. "
          "The gold border updated while the protection snapshot still represented wood.")


def configure_client(scale, directory=CLIENT, locale="en_us"):
    (directory / "options.txt").write_text(
        f"version:3120\nlang:{locale}\nguiScale:{scale}\nfullscreen:true\npauseOnLostFocus:false\n"
        "renderDistance:3\nsimulationDistance:3\nshowSubtitles:false\nsoundCategory_master:0.0\n"
    )


def player_data(console, path):
    return console.command(f"data get entity {PLAYER} {path}")


def charge(console):
    result = player_data(console, 'ForgeData."passiveshield:protection".fraction')
    value = re.search(r"(-?[0-9]+(?:[.][0-9]+)?(?:[eE][+-]?[0-9]+)?)d$", result)
    return float(value[1]) if value else None


def active_player(console):
    return PLAYER in console.command("list")


def expect_hud(client, description, scale=2):
    def capture():
        image = ImageGrab.grab()
        return image if shield_bar(image, scale) else None

    return wait_for(description, capture, client, 30)


def stop_server(server, console):
    with contextlib.suppress(ConnectionError):
        console.command("stop")
    if server.wait(timeout=60) != 0:
        raise RuntimeError("The dedicated server failed to save and shut down")


POSE_FRAMES = ("first-person", "third-person-back", "third-person-front")
POSE_MARKERS = ("check-shield-pose", "shield-pose-passed", "shield-preview-idle", "shield-preview-main")


def start_pose_capture(directory, idle=False, main_hand=False):
    for marker in POSE_MARKERS:
        (directory / marker).unlink(missing_ok=True)
    for frame in (*POSE_FRAMES, "first-person-main", "multiplayer-observer"):
        (directory / "screenshots" / f"shield-{frame}.png").unlink(missing_ok=True)
    if idle:
        (directory / "shield-preview-idle").touch()
    if main_hand:
        (directory / "shield-preview-main").touch()
    (directory / "check-shield-pose").touch()


def collect_pose_capture(directory, process, frames, destination, prefix):
    wait_for(f"{prefix} model renders", (directory / "shield-pose-passed").exists, process, 27)
    destination.mkdir(parents=True, exist_ok=True)
    for frame in frames:
        screenshot = directory / "screenshots" / f"shield-{frame}.png"

        def complete_image():
            try:
                with Image.open(screenshot) as captured:
                    captured.load()
                    return captured.copy()
            except (FileNotFoundError, OSError):
                return None

        captured = wait_for(frame + " screenshot", complete_image, process, 10)
        captured.save(destination / f"{prefix}-{frame}.png")
    (directory / "check-shield-pose").unlink()


def shield_comparison():
    names = ("Madeira", "Pedra", "Ferro", "Ouro", "Esmeralda", "Diamante", "Netherita")
    columns = ("Inventário", "Primeira pessoa", "Terceira pessoa", "Defesa automática")
    frames = ("idle-first-person", "idle-third-person-front", "defense-third-person-front")
    sheet = Image.new("RGB", (1160, 7 * 171 + 45), (26, 30, 38))
    draw = ImageDraw.Draw(sheet)
    for index, label in enumerate(columns):
        draw.text((16 + index * 290, 16), label, fill=(240, 244, 248))
    for tier, (item, name) in enumerate(zip(ITEMS, names), start=1):
        y = 35 + (tier - 1) * 171
        draw.text((16, y + 5), f"{tier}. {name}", fill=(240, 244, 248))
        with Image.open(SCREENSHOTS / f"inventory-tier-{tier}.png") as icon:
            sheet.paste(icon.resize((96, 96), Image.Resampling.NEAREST), (103, y + 35))
        for column, frame in enumerate(frames, start=1):
            path = SCREENSHOTS / "shield-models" / item.split(":")[1] / (frame + ".png")
            with Image.open(path) as shot:
                shot.thumbnail((284, 160), Image.Resampling.LANCZOS)
                sheet.paste(shot, (column * 290, y))
    sheet.save(SCREENSHOTS / "shield-model-comparison.png")


def defense_pose_checks(console, client, coordinates):
    configure_client(2, OBSERVER_CLIENT, "pt_br")
    with minecraft("client", ROOT / "observer.log", observer=True) as observer:
        wait_for("the observing client joining", lambda: OBSERVER in console.command("list"), observer, 360)
        x, y, z = (float(number) for number in coordinates)
        console.command(f"gamemode spectator {OBSERVER}")
        console.command(f"tp {OBSERVER} {x} {y} {z + 4} 180 0")
        console.command(f"tp {PLAYER} {x} {y} {z} 0 0")
        time.sleep(2)  # Allow the observing client to load chunks and start tracking the target.
        for item in ITEMS:
            name = item.split(":")[1]
            destination = SCREENSHOTS / "shield-models" / name
            console.command(f"item replace entity {PLAYER} weapon.offhand with minecraft:air")
            console.command(f"item replace entity {PLAYER} weapon.mainhand with {item}")
            time.sleep(0.8)
            start_pose_capture(CLIENT, idle=True, main_hand=True)
            collect_pose_capture(CLIENT, client, ("first-person-main",), destination, "idle")

            console.command(f"item replace entity {PLAYER} weapon.mainhand with minecraft:air")
            console.command(f"item replace entity {PLAYER} weapon.offhand with {item}")
            expect_material(client, item, "full", f"full charge before capturing {item}", scale=3)
            start_pose_capture(CLIENT, idle=True)
            collect_pose_capture(CLIENT, client, POSE_FRAMES, destination, "idle")

            start_pose_capture(CLIENT)
            start_pose_capture(OBSERVER_CLIENT)
            console.command(f"effect clear {PLAYER} minecraft:fire_resistance")
            console.command(f"execute at {PLAYER} run setblock ~ ~ ~ minecraft:fire")
            local_passed = CLIENT / "shield-pose-passed"
            observer_passed = OBSERVER_CLIENT / "shield-pose-passed"
            wait_for("the defending player to render all three camera modes during absorption",
                     local_passed.exists, client, 20, interval=0.1)
            wait_for("another client to render the defending player's raised shield",
                     observer_passed.exists, observer, 20, interval=0.1)
            console.command(f"execute at {PLAYER} run setblock ~ ~ ~ minecraft:air")
            console.command(f"effect give {PLAYER} minecraft:fire_resistance 30 0 true")
            collect_pose_capture(CLIENT, client, POSE_FRAMES, destination, "defense")
            collect_pose_capture(OBSERVER_CLIENT, observer, ("multiplayer-observer",), destination, "defense")
    shield_comparison()
    print("::notice title=Shield defense render::Verified all seven shields in both first-person hands, "
          "front and rear third-person views at rest and during absorption, and the raised shields from "
          "a second player's client. English and Brazilian Portuguese tooltips passed.")


def capture_world_items(console):
    item = '{id:"passiveshield:netherite_shield",Count:1b,tag:{Enchantments:[{id:"minecraft:unbreaking",lvl:1s}]}}'
    tag = 'Tags:["shield_render_fixture"]'
    fixtures = (
        ('item', '~0.3 ~0.1 ~2', f'{tag},Item:{item},PickupDelay:32767s,NoGravity:1b'),
        ('item_frame', '~-1 ~1 ~3', f'{tag},Facing:2b,Fixed:1b,Item:{item}'),
        ('armor_stand', '~1.3 ~ ~3', f'{tag},ShowArms:1b,Rotation:[180f,0f],HandItems:[{{}},{item}]'),
    )
    try:
        for entity, position, properties in fixtures:
            result = console.command(f"execute at {PLAYER} run summon minecraft:{entity} {position} {{{properties}}}")
            if "Summoned new" not in result:
                raise RuntimeError(f"Could not create the {entity} model fixture: {result}")
        time.sleep(1)
        ImageGrab.grab().save(SCREENSHOTS / "shield-ground-frame-and-armor-stand.png")
    finally:
        console.command("kill @e[tag=shield_render_fixture]")


def lifecycle_checks(password):
    configure_client(3)
    with minecraft("server", ROOT / "dedicated-restarted.log") as server:
        console = wait_for("the restarted server", lambda: open_console(password), server, 180)
        with contextlib.closing(console.connection):
            with minecraft("client", ROOT / "client-reconnected.log") as client:
                wait_for("the client to reconnect", lambda: active_player(console), client, 360)
                restored = charge(console)
                wait_data = player_data(console, 'ForgeData."passiveshield:protection".wait')
                remaining_wait = re.search(r" ([0-9]+)$", wait_data)
                if restored is None or not 0 < restored < 1 or not remaining_wait or not int(remaining_wait[1]):
                    raise RuntimeError(f"The saved charge and cooldown were not restored: {restored}, {wait_data}")
                expect_material(client, ITEMS[-1], "full", "the netherite border at GUI scale 3", 3).save(
                    SCREENSHOTS / "reconnected-scale-3.png")

                position = player_data(console, "Pos")
                coordinates = re.findall(r"(-?[0-9]+(?:[.][0-9]+)?(?:[eE][+-]?[0-9]+)?)d", position)
                if len(coordinates) != 3:
                    raise RuntimeError(f"Could not read the player's position: {position}")
                defense_pose_checks(console, client, coordinates)
                capture_world_items(console)
                expect_hud(client, "the shield to recharge after the pose test", 3)
                console.command(f"gamemode spectator {PLAYER}")
                console.command(f"execute in minecraft:the_nether run tp {PLAYER} 0 110 0")
                wait_for("the player changing dimension",
                         lambda: "the_nether" in player_data(console, "Dimension"), client, 15)
                if charge(console) != 1:
                    raise RuntimeError("Changing dimension discarded the shield charge")
                console.command(f"execute in minecraft:overworld run tp {PLAYER} {' '.join(coordinates)}")
                wait_for("the player returning to the Overworld",
                         lambda: "overworld" in player_data(console, "Dimension"), client, 15)
                console.command(f"gamemode survival {PLAYER}")
                console.command("gamerule keepInventory true")
                console.command("gamerule doImmediateRespawn true")
                console.command(f"kill {PLAYER}")

                def respawned_with_empty_charge():
                    restored_charge = charge(console)
                    return restored_charge is not None and restored_charge < 0.25

                wait_for("the shield to reset after death and respawn", respawned_with_empty_charge, client, 12)
                expect_hud(client, "the shield to refill after respawn at GUI scale 3", 3).save(
                    SCREENSHOTS / "respawned-scale-3.png")
            wait_for("the client to disconnect", lambda: not active_player(console), server, 20)
            stop_server(server, console)
    print("::notice title=World and player lifecycle::"
          "Partial charge survived saving, restarting and reconnecting. Charge survived dimension changes "
          "and reset on respawn. The client rendered the HUD at GUI scale 3.")


def main():
    for directory in (SERVER, CLIENT, OBSERVER_CLIENT, SINGLEPLAYER_CLIENT, SCREENSHOTS):
        directory.mkdir(parents=True, exist_ok=True)
    for directory in (CLIENT, OBSERVER_CLIENT):
        for marker in (*POSE_MARKERS, "check-shield-sprites", "shield-inventory-ready"):
            (directory / marker).unlink(missing_ok=True)
    password = secrets.token_hex(16)
    (SERVER / "eula.txt").write_text("eula=true\n")
    settings = {
        "server-ip": "127.0.0.1", "server-port": "25565", "enable-rcon": "true",
        "rcon.port": str(PORT), "rcon.password": password, "online-mode": "false",
        "spawn-protection": "0", "view-distance": "3", "simulation-distance": "3",
        "level-type": "minecraft:flat", "difficulty": "peaceful", "max-tick-time": "120000",
    }
    (SERVER / "server.properties").write_text("".join(f"{key}={value}\n" for key, value in settings.items()))
    configure_client(2)
    server_log = ROOT / "dedicated.log"
    client_log = ROOT / "client.log"
    try:
        with minecraft("server", server_log) as server:
            console = wait_for("the dedicated server's local console", lambda: open_console(password), server, 180)
            with minecraft("client", client_log) as client:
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

                    image = expect_material(client, item, "full", f"the filled HUD and {item} border")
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
                check_inventory_sprites(console, client)
                check_combat_colors(console, client)
                console.command(f"item replace entity {PLAYER} weapon.offhand with minecraft:air")
                wait_for("the entire HUD to disappear after unequip", lambda: material_hud(ImageGrab.grab(), 2) is None, client, 10)
                ImageGrab.grab().save(SCREENSHOTS / "unequipped.png")
                # Equip the full shield again, reduce its charge and save the active cooldown.
                console.command(f"item replace entity {PLAYER} weapon.offhand with {ITEMS[-1]}")
                console.command("gamerule doFireTick false")
                console.command(f"execute at {PLAYER} run setblock ~ ~ ~ minecraft:fire")

                def light_damage_absorbed():
                    remaining = charge(console)
                    return remaining is not None and 0 < remaining < 1

                wait_for("fire to drain part of the equipped shield", light_damage_absorbed, client, 12)
                console.command(f"execute at {PLAYER} run setblock ~ ~ ~ minecraft:air")
                console.command(f"effect give {PLAYER} minecraft:fire_resistance 30 0 true")
            with contextlib.closing(console.connection):
                wait_for("the client to disconnect", lambda: not active_player(console), server, 20)
                stop_server(server, console)
        lifecycle_checks(password)
        singleplayer_checks()
    except Exception:
        with contextlib.suppress(OSError):
            ImageGrab.grab().save(SCREENSHOTS / "failed.png")
        for report in (server_log, client_log, ROOT / "dedicated-restarted.log", ROOT / "client-reconnected.log", ROOT / "observer.log", ROOT / "singleplayer.log"):
            if report.exists():
                print(f"--- {report} ---")
                lines = report.read_text(errors="replace").splitlines()
                print("\n".join(line[:350] for line in lines[-30:]))
        raise
    print("::notice title=Forge client and dedicated server::"
          "Seven material borders shared the same blue fill. The outline held its size and position across scales; "
          "borders rendered during partial, waiting, depleted and regenerating states and disappeared on unequip.")


def run_smoke():
    try:
        main()
    except (TimeoutError, RuntimeError) as error:
        # Forge 43's SecureJarHandler may lose its shared ZIP channel after a thread interrupt.
        # https://github.com/McModLauncher/securejarhandler/issues/37
        if isinstance(error, RuntimeError) and not str(error).startswith("Minecraft exited"):
            raise
        unavailable_class = re.compile(
            r"ClassNotFoundException: (?:net\.minecraft\.CrashReportCategory|com\.mojang\.blaze3d\.audio\.SoundBuffer)"
        )
        if not any(unavailable_class.search(log.read_text(errors="replace")) for log in ROOT.glob("*.log")):
            raise
        traceback.print_exc()
        prior = Path(tempfile.mkdtemp(prefix="forge-smoke-", dir=ROOT.parent))
        ROOT.rename(prior / "attempt")
        print("::warning title=Forge startup race::Retrying graphical checks after SecureJarHandler lost its JAR channel.")
        try:
            main()
        finally:
            for log in (prior / "attempt").glob("*.log"):
                shutil.copy2(log, ROOT / ("first-attempt-" + log.name))


if __name__ == "__main__":
    run_smoke()
