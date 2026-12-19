# Maps and field journal

Tools → Maps and waypoints → Places accepts decimal latitude,longitude and a name. Fill From to see straight-line distances and initial true bearings, not magnetic headings. GPS is optional: tap for one foreground reading (90 s timeout, shown as a countdown). A reading is accepted when it arrives fresh, whatever the phone clock says. With approximate-only location the result is labelled Approximate position, shows 3 decimals and keeps its ±accuracy; a place saved from it is listed as Saved approximate position, not as a GPS snapshot. Denial, missing GPS or no fix? Use manual entry. All saved points are historical, never live navigation.

Notes → Link a place opens the same list. Open a waypoint to link saved notes by ID, copy a photo (RGB pixels only, up to 512 px, one per place and eight total), delete the place or append a stop. Missing notes can be unlinked. Route supports repeated stops and reordering; up to 100 places and 100 stops. Preview exports only stop order and attachment counts unless exact coordinates are checked. No names, text, timestamps, distances or image data. No route safety or dispatch service.

## One offline area

Map → Import offline area copies one local FK1 file after validation. Drag, zoom or reset; yellow dots are saved points. Outside the image and missing pixels are unavailable, never filled online. The map and journal live in private no-backup files, and each photo is a file of its own, so an edit does not rewrite the photos. Photo files that no saved place names are removed when the journal is opened, but nothing is removed while a set-aside journal exists. A set-aside journal is a file named after the journal with .damaged added, made when an unreadable journal is kept before a new one is started. A journal that cannot be read is left untouched: Retry journal reads it again, and Start a new journal keeps the unreadable file under another name after a confirmation. Imports replace only the map.

FK1 is an open, freely implementable profile of Netpbm PPM (binary P6); this profile specification is dedicated to the public domain under CC0 1.0. No map data is bundled. Use only authorized data and include its attribution and license. Header: printable ASCII, LF after every line, single spaces, 320 characters maximum per line:

    P6
    #<eight hexadecimal CRC32 digits>
    #FK1 <south> <west> <north> <east> <YYYY-MM-DD> <credit and license>
    <width> <height>
    255

CRC32 (IEEE) covers every byte from `#FK1` through the last pixel. Bounds are outer edges in WGS84 decimal degrees, increasing, no antimeridian wrap. North-up linear latitude/longitude. Exactly width × height RGB triples (8 bits/channel), west to east, north to south, no trailer. Pure magenta (255,0,255) means missing. Maximum 2048 per side and 1,048,576 pixels total. CRC detects damage, not authenticity.

Example synthetic test area (Python, CC0; not geographical data):

    import zlib
    body = b'#FK1 -10 170 10 180 2025-01-31 Synthetic CC0\n2 1\n255\n' + bytes([1,2,3,255,0,255])
    with open('example.ppm', 'wb') as out:
        out.write(b'P6\n#%08x\n' % zlib.crc32(body) + body)
