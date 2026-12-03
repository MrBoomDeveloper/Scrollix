#!/usr/bin/env python3
"""StatusNotifierItem tray for desktops that only expose SNI (Wayland).

AWT SystemTray uses the X11 XEmbed protocol, so it reports "unsupported" on
Hyprland, sway and GNOME even when waybar or an AppIndicator host is running.
This helper registers a real org.kde.StatusNotifierItem on the session bus.
The JVM starts it and exchanges plain lines over stdin/stdout:

    stdin:   "unread N" | "quit"
    stdout:  "ready" | "activate" | "quit"

Requires python3-gi (PyGObject), which ships with most Linux desktops.
"""

import os
import struct
import sys
import tempfile
import threading
import zlib

import gi

gi.require_version("Gio", "2.0")
from gi.repository import Gio, GLib

SNI_XML = """
<node>
  <interface name="org.kde.StatusNotifierItem">
    <property name="Category" type="s" access="read"/>
    <property name="Id" type="s" access="read"/>
    <property name="Title" type="s" access="read"/>
    <property name="Status" type="s" access="read"/>
    <property name="IconPixmap" type="a(iiay)" access="read"/>
    <property name="IconName" type="s" access="read"/>
    <property name="Menu" type="o" access="read"/>
    <property name="ItemIsMenu" type="b" access="read"/>
    <method name="Activate">
      <arg name="x" type="i" direction="in"/>
      <arg name="y" type="i" direction="in"/>
    </method>
    <method name="SecondaryActivate">
      <arg name="x" type="i" direction="in"/>
      <arg name="y" type="i" direction="in"/>
    </method>
    <method name="ContextMenu">
      <arg name="x" type="i" direction="in"/>
      <arg name="y" type="i" direction="in"/>
    </method>
    <signal name="NewIcon"/>
    <signal name="NewTitle"/>
  </interface>
</node>
"""

MENU_XML = """
<node>
  <interface name="com.canonical.dbusmenu">
    <property name="Version" type="u" access="read"/>
    <property name="TextDirection" type="s" access="read"/>
    <property name="Status" type="s" access="read"/>
    <property name="IconThemePath" type="as" access="read"/>
    <method name="GetLayout">
      <arg name="parentId" type="i" direction="in"/>
      <arg name="recursionDepth" type="i" direction="in"/>
      <arg name="propertyNames" type="as" direction="in"/>
      <arg name="revision" type="u" direction="out"/>
      <arg name="layout" type="(ia{sv}av)" direction="out"/>
    </method>
    <method name="GetGroupProperties">
      <arg name="ids" type="ai" direction="in"/>
      <arg name="propertyNames" type="as" direction="in"/>
      <arg name="properties" type="a(ia{sv})" direction="out"/>
    </method>
    <method name="Event">
      <arg name="id" type="i" direction="in"/>
      <arg name="eventId" type="s" direction="in"/>
      <arg name="data" type="v" direction="in"/>
      <arg name="timestamp" type="u" direction="in"/>
    </method>
    <method name="AboutToShow">
      <arg name="id" type="i" direction="in"/>
      <arg name="needUpdate" type="b" direction="out"/>
    </method>
    <method name="AboutToShowGroup">
      <arg name="ids" type="ai" direction="in"/>
      <arg name="updatesNeeded" type="ai" direction="out"/>
      <arg name="idErrors" type="ai" direction="out"/>
    </method>
  </interface>
</node>
"""

BUS_NAME = "org.kde.StatusNotifierItem-{}-1".format(__import__("os").getpid())
ITEM_PATH = "/StatusNotifierItem"
MENU_PATH = "/MenuBar"
WATCHER = "org.kde.StatusNotifierWatcher"
WATCHER_PATH = "/StatusNotifierWatcher"

unread = int(sys.argv[1]) if len(sys.argv) > 1 else 0
activated = threading.Event()
quit_requested = threading.Event()


def emit(line):
    try:
        sys.stdout.write(line + "\n")
        sys.stdout.flush()
    except Exception:
        pass


def icon_pixels(count):
    """32x32 BGRA icon: purple bubble with an optional red unread badge."""
    size = 32
    data = bytearray(b"\x00" * (size * size * 4))

    def px(x, y, r, g, b, a=255):
        if 0 <= x < size and 0 <= y < size:
            i = (y * size + x) * 4
            data[i] = b
            data[i + 1] = g
            data[i + 2] = r
            data[i + 3] = a

    def rounded_rect(x0, y0, x1, y1, radius, color):
        r, g, b = color
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                dx = max(x0 + radius - x, 0, x - (x1 - radius))
                dy = max(y0 + radius - y, 0, y - (y1 - radius))
                if dx * dx + dy * dy <= radius * radius:
                    px(x, y, r, g, b)

    rounded_rect(0, 0, 31, 31, 7, (0x3A, 0x1E, 0x5A))
    rounded_rect(6, 7, 25, 20, 4, (255, 255, 255))
    for y in range(20, 25):
        for x in range(10, 16):
            if x - 10 <= 15 - y and y >= 20:
                px(x, y, 255, 255, 255)

    if count > 0:
        for y in range(19, 31):
            for x in range(19, 31):
                if (x - 25) ** 2 + (y - 25) ** 2 <= 36:
                    px(x, y, 0xE5, 0x39, 0x35)

    return bytes(data)


def pixmap(count):
    """Pixmaps for hosts that draw IconPixmap instead of IconName."""
    size = 32
    return [(size, size, icon_pixels(count))]


ICON_PATH = os.path.join(
    tempfile.gettempdir(),
    "scrollix-tray-{}.png".format(os.getpid()),
)
_written_icon = {"count": None, "path": None}


def icon_name(count):
    """Writes the icon to a PNG file and returns its path.

    Quickshell (BoomShell) paints only the IconName of a tray item and ignores
    IconPixmap, so the same artwork is published as a PNG. A name that contains
    a slash is loaded as a file, without a theme lookup.
    """
    if _written_icon["count"] == count and _written_icon["path"]:
        return _written_icon["path"]

    size = 32
    pixels = icon_pixels(count)
    raw = bytearray()

    for y in range(size):
        raw.append(0)  # PNG filter type "None"
        for x in range(size):
            index = (y * size + x) * 4
            # The pixmap is BGRA, a PNG stores RGBA.
            raw += bytes((
                pixels[index + 2],
                pixels[index + 1],
                pixels[index],
                pixels[index + 3],
            ))

    def chunk(tag, payload):
        return (
            struct.pack(">I", len(payload)) +
            tag + payload +
            struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
        )

    png = (
        b"\x89PNG\r\n\x1a\n" +
        chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) +
        chunk(b"IDAT", zlib.compress(bytes(raw), 9)) +
        chunk(b"IEND", b"")
    )

    try:
        with open(ICON_PATH, "wb") as file:
            file.write(png)
    except OSError:
        return ""

    _written_icon["count"] = count
    _written_icon["path"] = ICON_PATH
    return ICON_PATH


def menu_node(item_id, props, children=()):
    """One `(ia{sv}av)` node of the tray menu.

    Children of the `av` array must be GLib.Variant instances: PyGObject
    rejects a plain tuple there, and a rejected layout left the host with an
    empty popup (the tray item appeared, its menu had nothing in it).
    """
    return (item_id, props, list(children))


def string(value):
    return GLib.Variant("s", value)


def boolean(value):
    return GLib.Variant("b", value)


def menu_item_props(item_id):
    """Properties of one menu entry, shared by GetLayout and GetGroupProperties.

    Both replies carry the same set: a host that builds its menu from
    GetGroupProperties alone must still see the item as visible and enabled.
    """
    if item_id == 0:
        return {"children-display": string("submenu")}
    if item_id == 1:
        return {
            "label": string("Open Scrollix"),
            "visible": boolean(True),
            "enabled": boolean(True),
        }
    if item_id == 2:
        return {"type": string("separator"), "visible": boolean(True)}
    if item_id == 3:
        return {
            "label": string("Quit"),
            "visible": boolean(True),
            "enabled": boolean(True),
        }
    return {}


def menu_layout(parent_id=0, recursion_depth=-1):
    """Plain `(id, props, children)` layout for a `(ia{sv}av)` field.

    Returned as a plain tuple on purpose: passing a GLib.Variant where the
    reply declares `(ia{sv}av)` makes PyGObject rebuild the value from its
    deep-unpacked form, which fails on the `a{sv}` entries.
    """
    if parent_id != 0:
        # Only the root has items; a submenu query gets an empty node.
        return menu_node(parent_id, menu_item_props(parent_id))

    children = []

    if recursion_depth != 0:
        children = [
            menu_node(item_id, menu_item_props(item_id))
            for item_id in (1, 2, 3)
        ]

    return menu_node(
        0,
        menu_item_props(0),
        [GLib.Variant("(ia{sv}av)", child) for child in children],
    )


class Sni:
    def __init__(self, connection):
        self.connection = connection
        self.revision = 1

        self.item_info = Gio.DBusNodeInfo.new_for_xml(SNI_XML).interfaces[0]
        self.menu_info = Gio.DBusNodeInfo.new_for_xml(MENU_XML).interfaces[0]

    def method_call(self, connection, sender, path, interface, method, params, invocation):
        try:
            self.dispatch(interface, method, params, invocation)
        except Exception:
            # A handler that raises never answers, and the host then shows an
            # empty popup. Always reply, even when the reply is empty.
            self.reply_empty(method, invocation)

    def dispatch(self, interface, method, params, invocation):
        if interface == "org.kde.StatusNotifierItem":
            if method in ("Activate", "SecondaryActivate"):
                emit("activate")
            invocation.return_value(None)
        elif interface == "com.canonical.dbusmenu":
            self.menu_call(method, params, invocation)
        else:
            invocation.return_value(None)

    def reply_empty(self, method, invocation):
        try:
            if method == "GetLayout":
                invocation.return_value(
                    GLib.Variant("(u(ia{sv}av))", (self.revision, menu_layout(0, 0)))
                )
            elif method == "GetGroupProperties":
                invocation.return_value(GLib.Variant("(a(ia{sv}))", ([],)))
            elif method == "AboutToShow":
                invocation.return_value(GLib.Variant("(b)", (False,)))
            elif method == "AboutToShowGroup":
                invocation.return_value(GLib.Variant("(aiai)", ([], [])))
            else:
                invocation.return_value(None)
        except Exception:
            pass

    def menu_call(self, method, params, invocation):
        if method == "GetLayout":
            # The revision is an output argument, not an input one: the call
            # carries only parentId, recursionDepth and propertyNames.
            parent_id, recursion_depth, _names = params.unpack()
            invocation.return_value(
                GLib.Variant(
                    "(u(ia{sv}av))",
                    (self.revision, menu_layout(parent_id, recursion_depth)),
                )
            )
        elif method == "GetGroupProperties":
            ids = params.unpack()[0]
            props = [(item_id, menu_item_props(item_id)) for item_id in ids]
            invocation.return_value(GLib.Variant("(a(ia{sv}))", (props,)))
        elif method == "Event":
            item_id, event_id, _data, _timestamp = params.unpack()
            if event_id == "clicked":
                if item_id == 1:
                    emit("activate")
                elif item_id == 3:
                    quit_requested.set()
                    emit("quit")
            invocation.return_value(None)
        elif method == "AboutToShow":
            invocation.return_value(GLib.Variant("(b)", (False,)))
        elif method == "AboutToShowGroup":
            invocation.return_value(GLib.Variant("(aiai)", ([], [])))
        else:
            invocation.return_value(None)

    def get_property(self, connection, sender, path, interface, prop):
        if interface == "org.kde.StatusNotifierItem":
            if prop == "Category":
                return GLib.Variant("s", "ApplicationStatus")
            if prop == "Id":
                return GLib.Variant("s", "scrollix")
            if prop == "Title":
                return GLib.Variant("s", "Scrollix")
            if prop == "Status":
                return GLib.Variant("s", "Active")
            if prop == "IconPixmap":
                return GLib.Variant("a(iiay)", pixmap(unread))
            if prop == "IconName":
                return GLib.Variant("s", icon_name(unread))
            if prop == "Menu":
                return GLib.Variant("o", MENU_PATH)
            if prop == "ItemIsMenu":
                return GLib.Variant("b", False)
        if interface == "com.canonical.dbusmenu":
            if prop == "Version":
                return GLib.Variant("u", 3)
            if prop == "TextDirection":
                return GLib.Variant("s", "ltr")
            if prop == "Status":
                return GLib.Variant("s", "normal")
            if prop == "IconThemePath":
                return GLib.Variant("as", [])
        return None

    def register(self):
        self.connection.register_object(
            ITEM_PATH,
            self.item_info,
            self.method_call,
            self.get_property,
            None,
        )
        self.connection.register_object(
            MENU_PATH,
            self.menu_info,
            self.method_call,
            self.get_property,
            None,
        )
        self.connection.call_sync(
            WATCHER,
            WATCHER_PATH,
            WATCHER,
            "RegisterStatusNotifierItem",
            GLib.Variant("(s)", (BUS_NAME,)),
            None,
            Gio.DBusCallFlags.NONE,
            5000,
            None,
        )


def read_commands(sni, loop):
    for line in sys.stdin:
        command = line.strip()
        if command.startswith("unread "):
            global unread
            try:
                unread = int(command.split(" ", 1)[1])
            except ValueError:
                continue
            GLib.idle_add(refresh_icon, sni)
        elif command == "quit":
            GLib.idle_add(loop.quit)
            break

    # The JVM may exit without sending "quit" (crash or SIGKILL); without this
    # the helper would stay registered as a dead tray icon forever.
    GLib.idle_add(loop.quit)


def refresh_icon(sni):
    # The unread badge changes the artwork, so the PNG behind IconName is
    # rewritten before the host is asked to read the item again.
    icon_name(unread)

    # NewIcon makes hosts re-read IconName and IconPixmap; NewTitle updates the
    # tooltip.
    for signal in ("NewIcon", "NewTitle"):
        try:
            sni.connection.emit_signal(None, ITEM_PATH, "org.kde.StatusNotifierItem", signal, None)
        except Exception:
            pass
    return False


def main():
    connection = Gio.bus_get_sync(Gio.BusType.SESSION, None)
    sni = Sni(connection)

    Gio.bus_own_name_on_connection(
        connection,
        BUS_NAME,
        Gio.BusNameOwnerFlags.NONE,
        None,
        None,
    )

    # The PNG behind IconName has to exist before the host reads the item.
    icon_name(unread)

    sni.register()
    emit("ready")

    loop = GLib.MainLoop()
    threading.Thread(target=read_commands, args=(sni, loop), daemon=True).start()
    loop.run()


if __name__ == "__main__":
    main()
