package ds.cooltool.cockpit.icon

/**
 * Cockpit icon set: 24 dp grid, single stroke family, square caps, miter joins.
 * Path data copied verbatim from the Cockpit HUD mockup (`assets/cockpit.html`), except the
 * alignment/app glyphs after [Log], drawn here on the same grid and stroke rules.
 * Layout-mode glyphs are filled schematic blocks; all others are stroked. A stroked glyph
 * may add [solid] parts (filled, same grid), such as the alien's eyes.
 */
enum class CockpitIcon(val path: String, val filled: Boolean = false, val solid: String? = null) {
    Panel("M3 4h18v16H3z M3 9h18 M9 9v11"),
    // Original spectrum glyph, matching the 24 dp stroked Cockpit family.
    Equalizer("M4 10v10 M8 5v15 M12 8v12 M16 3v17 M20 12v8"),
    Sensors("M3 7h11 M18 7h3 M14 4v6 M3 17h3 M10 17h11 M6 14v6"),
    Profiles("M12 3l9 4.5-9 4.5-9-4.5z M3 12l9 4.5 9-4.5 M3 16.5l9 4.5 9-4.5"),
    Advanced("M9.98 5.40 L10.50 2.52 L13.50 2.52 L14.02 5.40 L15.24 5.91 L17.64 4.23 L19.77 6.36 L18.09 8.76 L18.60 9.98 L21.48 10.50 L21.48 13.50 L18.60 14.02 L18.09 15.24 L19.77 17.64 L17.64 19.77 L15.24 18.09 L14.02 18.60 L13.50 21.48 L10.50 21.48 L9.98 18.60 L8.76 18.09 L6.36 19.77 L4.23 17.64 L5.91 15.24 L5.40 14.02 L2.52 13.50 L2.52 10.50 L5.40 9.98 L5.91 8.76 L4.23 6.36 L6.36 4.23 L8.76 5.91Z M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),
    Power("M12 3v8 M6.3 6.3a8 8 0 1 0 11.4 0"),
    Rows("M4.25 5h15.5a1.25 1.25 0 0 1 1.25 1.25v2.5a1.25 1.25 0 0 1 -1.25 1.25h-15.5a1.25 1.25 0 0 1 -1.25 -1.25v-2.5a1.25 1.25 0 0 1 1.25 -1.25z M4.25 14h15.5a1.25 1.25 0 0 1 1.25 1.25v2.5a1.25 1.25 0 0 1 -1.25 1.25h-15.5a1.25 1.25 0 0 1 -1.25 -1.25v-2.5a1.25 1.25 0 0 1 1.25 -1.25z", filled = true),
    Columns("M4.25 3h4.5a1.25 1.25 0 0 1 1.25 1.25v15.5a1.25 1.25 0 0 1 -1.25 1.25h-4.5a1.25 1.25 0 0 1 -1.25 -1.25v-15.5a1.25 1.25 0 0 1 1.25 -1.25z M15.25 3h4.5a1.25 1.25 0 0 1 1.25 1.25v15.5a1.25 1.25 0 0 1 -1.25 1.25h-4.5a1.25 1.25 0 0 1 -1.25 -1.25v-15.5a1.25 1.25 0 0 1 1.25 -1.25z", filled = true),
    Flow("M4.25 5h7.5a1.25 1.25 0 0 1 1.25 1.25v2.5a1.25 1.25 0 0 1 -1.25 1.25h-7.5a1.25 1.25 0 0 1 -1.25 -1.25v-2.5a1.25 1.25 0 0 1 1.25 -1.25z M17.25 5h2.5a1.25 1.25 0 0 1 1.25 1.25v2.5a1.25 1.25 0 0 1 -1.25 1.25h-2.5a1.25 1.25 0 0 1 -1.25 -1.25v-2.5a1.25 1.25 0 0 1 1.25 -1.25z M4.25 14h2.5a1.25 1.25 0 0 1 1.25 1.25v2.5a1.25 1.25 0 0 1 -1.25 1.25h-2.5a1.25 1.25 0 0 1 -1.25 -1.25v-2.5a1.25 1.25 0 0 1 1.25 -1.25z M12.25 14h7.5a1.25 1.25 0 0 1 1.25 1.25v2.5a1.25 1.25 0 0 1 -1.25 1.25h-7.5a1.25 1.25 0 0 1 -1.25 -1.25v-2.5a1.25 1.25 0 0 1 1.25 -1.25z", filled = true),
    // Gauges position: an arrow pointing at the edge line the gauges sit against.
    GaugesLeft("M4 5v14 M20 12H8 M12 8l-4 4 4 4"),
    GaugesTop("M5 4h14 M12 20V8 M8 12l4-4 4 4"),
    GaugesRight("M20 5v14 M4 12h12 M12 8l4 4-4 4"),
    GaugesBottom("M5 20h14 M12 4v12 M8 12l4 4 4-4"),
    Cpu("M7 7h10v10H7z M10 10h4v4h-4z M9 3v4 M15 3v4 M9 17v4 M15 17v4 M3 9h4 M3 15h4 M17 9h4 M17 15h4"),
    // Graphics card side view: mounting bracket, board with two fans, PCIe edge connector.
    Gpu("M3 3v18 M3 6h18v11H3 M5.5 11.5a3 3 0 1 0 6 0a3 3 0 1 0-6 0 M12.5 11.5a3 3 0 1 0 6 0a3 3 0 1 0-6 0 M8.5 11.5h.01 M15.5 11.5h.01 M8 17v3h8v-3"),
    Frequency("M2 16h4V8h4v8h4V8h4v8h4"),
    Battery("M3 7h16v10H3z M19 10h2v4h-2 M6 10h7v4H6z"),
    // Symmetric DIP package: notch on the left, three pins on each long side.
    Memory("M3 7h18v10H3z M3 10a2 2 0 0 1 0 4 M7 3v4 M12 3v4 M17 3v4 M7 17v4 M12 17v4 M17 17v4"),
    Storage("M3 13h18v7H3z M3 13l3-8h12l3 8 M7 16.5h.01 M11 16.5h.01"),
    Temperature("M10 4a2 2 0 0 1 4 0v10a4 4 0 1 1-4 0z M12 9v8"),
    Fan("M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0 M12 10c-.5-4 .5-7 3.5-7 3 0 2.5 5-1.5 7.5 M14 12.6c3.6 1.6 5.6 4.2 4 6.6-1.6 2.4-5.4-.2-5.9-4.7 M10.1 13.2c-3.2 2.4-6.6 2.6-7.4.1-.8-2.6 4-4 7.3-1.5"),
    Voltage("M13 2 5 13h6l-1 9 8-11h-6z"),
    Current("M2 12h4l3-7 6 14 3-7h4"),
    Plug("M9 2v5 M15 2v5 M6 7h12v4a6 6 0 0 1-12 0z M12 17v5"),
    Wifi("M2 9a15 15 0 0 1 20 0 M5.5 12.5a10 10 0 0 1 13 0 M9 16a5 5 0 0 1 6 0 M12 19.5h.01"),
    Cellular("M4 18v2 M9 14v6 M14 10v10 M19 5v15"),
    Gps("M12 2v4 M12 18v4 M2 12h4 M18 12h4 M6 12a6 6 0 1 0 12 0a6 6 0 1 0-12 0 M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0"),
    Satellite("M9 12l3-3 3 3-3 3z M2.5 6.5l4-4 3 3-4 4z M14.5 18.5l4-4 3 3-4 4z M7.5 7.5l2 2 M14.5 14.5l2 2 M17 3a4 4 0 0 1 4 4 M17 6.5a.5.5 0 0 1 .5.5"),
    Network("M10 3h4v4h-4z M3 17h4v4H3z M17 17h4v4h-4z M12 7v5 M5 17v-5h14v5"),
    Bluetooth("M7 7l10 10-5 5V2l5 5L7 17"),
    Sim("M6 3h9l4 4v14H6z M9 11h6v6H9z"),
    Download("M12 3v12 M7 10l5 5 5-5 M4 20h16"),
    Upload("M12 15V3 M7 8l5-5 5 5 M4 20h16"),
    Chart("M3 3v18h18 M7 15l4-5 3 3 5-7"),
    Bars("M5 12h3v7H5z M10.5 6h3v13h-3z M16 9h3v10h-3z M3 21h18"),
    Gauge("M3.5 18a9 9 0 1 1 17 0 M12 14l4-5 M12 14h.01"),
    Label("M5 6V4h14v2 M12 4v16 M9 20h6"),
    Display("M3 4h18v12H3z M8 20h8 M12 16v4"),
    Overlay("M3 5h18v14H3z M12 12h7v5h-7z"),
    Apps("M4 4h7v7H4z M13 4h7v7h-7z M4 13h7v7H4z M13 13h7v7h-7z"),
    Time("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0 M12 7v5l3 2"),
    Date("M3 5h18v16H3z M3 10h18 M8 3v4 M16 3v4 M7 14h2 M11 14h2 M15 14h2 M7 17h2 M11 17h2"),
    Brightness("M8 12a4 4 0 1 0 8 0a4 4 0 1 0-8 0 M12 2v2 M12 20v2 M2 12h2 M20 12h2 M4.9 4.9l1.4 1.4 M17.7 17.7l1.4 1.4 M4.9 19.1l1.4-1.4 M17.7 6.3l1.4-1.4"),
    Opacity("M4 4h16v16H4z M4 14 14 4 M4 9l5-5 M9 20 20 9 M14 20l6-6"),
    Palette("M12 3a9 9 0 1 0 0 18c1.5 0 2-1 2-2s-1-1.5-1-2.5 1-1.5 2-1.5h2a4 4 0 0 0 4-4c0-4.5-4-8-9-8z M7.5 11h.01 M10 7h.01 M15 7h.01"),
    Move("M12 2v20 M2 12h20 M9 5l3-3 3 3 M9 19l3 3 3-3 M5 9l-3 3 3 3 M19 9l3 3-3 3"),
    On("M2 7h20v10H2z M14 9h6v6h-6z"),
    Off("M2 7h20v10H2z M4 9h6v6H4z"),
    Eye("M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),
    Lock("M5 11h14v10H5z M8 11V7a4 4 0 0 1 8 0v4"),
    Alert("M12 3l10 18H2z M12 10v5 M12 18h.01"),
    Reset("M3 12a9 9 0 1 0 3-6.7 M3 3v6h6"),
    Add("M12 5v14 M5 12h14"),
    Minus("M5 12h14"),
    Check("M5 12l5 5 9-10"),
    Close("M6 6l12 12 M18 6 6 18"),
    Back("M19 12H5 M11 6l-6 6 6 6"),
    Chevron("M6 9l6 6 6-6"),
    Grip("M9 6h.01 M15 6h.01 M9 12h.01 M15 12h.01 M9 18h.01 M15 18h.01"),
    More("M11 5a1 1 0 1 0 2 0a1 1 0 1 0-2 0 M11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0 M11 19a1 1 0 1 0 2 0a1 1 0 1 0-2 0"),
    Edit("M4 20h4L19 9l-4-4L4 16z M13 7l4 4"),
    Trash("M4 6h16 M9 6V3h6v3 M6 6l1 15h10l1-15"),
    Export("M14 3h7v7 M21 3l-9 9 M19 14v7H3V5h7"),
    Log("M5 3h14v18H5z M8 8h8 M8 12h8 M8 16h5"),
    // Additions drawn for the app in the same stroke family (not in the mockup).
    AlignLeft("M4 4v16 M21 12H9 M13 8l-4 4 4 4"),
    AlignCenter("M12 4v16 M2 12h6 M5 9l3 3-3 3 M22 12h-6 M19 9l-3 3 3 3"),
    AlignRight("M20 4v16 M3 12h12 M11 8l4 4-4 4"),
    AlignTop("M4 4h16 M12 21V9 M8 13l4-4 4 4"),
    AlignMiddle("M4 12h16 M12 2v6 M9 5l3 3 3-3 M12 22v-6 M9 19l3-3 3 3"),
    AlignBottom("M4 20h16 M12 3v12 M8 11l4 4 4-4"),
    Code("M8 7l-5 5 5 5 M16 7l5 5-5 5 M14 4l-4 16"),
    Heart("M12 20S3 15 3 9a4.5 4.5 0 0 1 9-1.5A4.5 4.5 0 0 1 21 9c0 6-9 11-9 11z"),
    Info("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0 M12 11v6 M12 7.5h.01"),
    Bell("M6 16v-5a6 6 0 0 1 12 0v5l2 2H4z M10 21h4"),
    // Extra sensor glyphs for the per-sensor icon picker, same stroke family.
    Phone("M7 2h10v20H7z M11 18.5h2"),
    SdCard("M6 7l4-4h8v18H6z M10 7v3 M13 7v3 M16 7v3"),
    Database("M5 6a7 2.5 0 1 0 14 0a7 2.5 0 1 0-14 0 M5 6v12a7 2.5 0 0 0 14 0V6 M5 12a7 2.5 0 0 0 14 0"),
    Cloud("M7 19a4.5 4.5 0 0 1-.6-8.96A6 6 0 0 1 17.8 9a5 5 0 0 1-.8 10z"),
    Speaker("M3 9h4l5-4v14l-5-4H3z M16 9a4 4 0 0 1 0 6 M18.5 6.5a7.5 7.5 0 0 1 0 11"),
    Hourglass("M6 3h12 M6 21h12 M7 3v3l5 6 5-6V3 M7 21v-3l5-6 5 6v3"),
    Antenna("M12 11v10 M8 21h8 M12 9.5h.01 M8.5 6a5 5 0 0 0 0 7 M15.5 6a5 5 0 0 1 0 7 M5.6 3a9 9 0 0 0 0 13 M18.4 3a9 9 0 0 1 0 13"),
    Flame("M12 2c0 4-6 6-6 12a6 6 0 0 0 12 0c0-3-1.5-5-3-6.5-.5 2-1.5 3-3 3.5 1.5-3 1-6 0-9z"),
    Percent("M17 5 7 19 M5 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0 M15 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0"),
    /** An envelope: mail and messages. */
    Mail("M3 5h18v14H3z M3 6l9 7 9-7"),
    // Shared setting glyphs: one per concept, reused by every control of that kind.
    /** Abstract size with no single axis; prefer [Width] or [Height] when the setting has one. */
    Size("M3 9V3h6 M21 15v6h-6 M3 3l18 18"),
    /** Any width: horizontal two-way arrow. */
    Width("M3 12h18 M7 8l-4 4 4 4 M17 8l4 4-4 4"),
    /** Any height: vertical two-way arrow. */
    Height("M12 3v18 M8 7l4-4 4 4 M8 17l4 4 4-4"),
    /** Any padding, gap or spacing. */
    Spacing("M3 4v16 M21 4v16 M7 12h10 M10 9l-3 3 3 3 M14 9l3 3-3 3"),
    /** Vertical padding, gap or spacing: [Spacing] turned upright. */
    SpacingVertical("M4 3h16 M4 21h16 M12 7v10 M9 10l3-3 3 3 M9 14l3 3 3-3"),
    /** Outline around text: an outlined capital A. */
    TextOutline("M3 21 10 3h4l7 18h-4l-1.6-4.5H8.6L7 21z M9.8 13h4.4L12 7.2z"),
    Corner("M4 20v-8a8 8 0 0 1 8-8h8"),
    /** One sensor's reading carried into another: a round source flows along a right-angled arrow into a square result. */
    Derived("M3 6a3 3 0 1 0 6 0a3 3 0 1 0-6 0 M6 9v9h7 M10 15l3 3-3 3 M15 15h6v6h-6z"),
    /** A house: Home Assistant sources and their connection. */
    Home("M3 10l9-7 9 7 M5 8.5V19h14V8.5 M10 19v-6h4v6"),
    /** A magnifier: search fields. */
    Search("M4 10.5a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0-13 0 M15.5 15.5L21 21"),
    /** Two overlapping sheets: duplicate / copy. */
    Copy("M8 8h12v12H8z M16 8V4H4v12h4"),
    /** A lattice transmission tower with two cross-arms and hanging insulators: grid power. */
    PowerLine("M12 2 7 22 M12 2l5 20 M4 6h16 M6 10h12 M4 6v2 M20 6v2 M6 10v2 M18 10v2 M9 14h6 M9 14l8 8 M15 14l-8 8"),
    /** A light bulb with its screw base. */
    Bulb("M9 16c0-2.5-3.5-4-3.5-8.5a6.5 6.5 0 0 1 13 0c0 4.5-3.5 6-3.5 8.5z M9.5 19h5 M10.5 22h3"),
    /** An old telephone handset: calls. */
    Handset("M5 3h4l2 5-2.5 1.5a11 11 0 0 0 6 6L16 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 5a2 2 0 0 1 2-2z"),
    /** A floppy disk: saving, backups, storage. */
    Floppy("M4 3h13l3 3v15H4z M8 3v5h7V3 M7 21v-7h10v7"),
    /** A tilted solar panel on a post: solar generation. */
    SolarPanel("M5 4h14l2 10H3z M4 9h16 M9 4l-1 10 M15 4l1 10 M12 14v7 M8 21h8"),
    /** A water drop: humidity, water. */
    Droplet("M12 3s-7 7.5-7 12a7 7 0 0 0 14 0c0-4.5-7-12-7-12z"),
    /** A classic alien head with slanted almond eyes. */
    Alien("M12 21.5C7.5 19 4.5 14.5 4.5 10a7.5 7.5 0 0 1 15 0c0 4.5-3 9-7.5 11.5z",
        solid = "M10.8 12.8C8.2 12.8 6.4 11.2 6.6 9.4C9 9.4 10.9 10.8 10.8 12.8z M13.2 12.8C15.8 12.8 17.6 11.2 17.4 9.4C15 9.4 13.1 10.8 13.2 12.8z");

    companion object {
        /** Specimen grouping used by the debug catalog. */
        val groups: List<Pair<String, List<CockpitIcon>>> = listOf(
            "Navigation" to listOf(Panel, Sensors, Profiles, Advanced, Power),
            "Layout modes" to listOf(Rows, Columns, Flow, GaugesLeft, GaugesTop, GaugesBottom, GaugesRight),
            "Hardware and sensors" to listOf(Cpu, Gpu, Frequency, Battery, Memory, Storage, Temperature, Fan, Voltage, Current, Plug),
            "Connectivity" to listOf(Wifi, Cellular, Gps, Satellite, Network, Bluetooth, Sim, Download, Upload),
            "Data and display" to listOf(Chart, Bars, Equalizer, Gauge, Label, Display, Overlay, Apps, Time, Date, Brightness, Opacity, Palette, Move),
            "States and actions" to listOf(On, Off, Eye, Lock, Alert, Reset, Add, Minus, Check, Close, Back, Chevron, Grip, More, Edit, Copy, Trash, Export, Log),
            "Alignment" to listOf(AlignLeft, AlignCenter, AlignRight, AlignTop, AlignMiddle, AlignBottom),
            "App" to listOf(Code, Heart, Info, Bell),
            "Sensor extras" to listOf(Phone, SdCard, Database, Cloud, Speaker, Hourglass, Antenna, Flame, Percent, Derived, Mail, Home,
                PowerLine, Bulb, Handset, Floppy, SolarPanel, Droplet, Alien),
            "Lists" to listOf(Search),
            "Settings" to listOf(Size, Width, Height, Spacing, SpacingVertical, Corner, TextOutline),
        )
    }
}
