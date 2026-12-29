"""Python 2.7-compatible MOI3 images.mcf codec using the factory libpng16 ABI."""
from __future__ import print_function
import ctypes
import gzip
import hashlib
import json
import os
import re
import stat
import struct
import tempfile
import zlib


MCF_MAGIC = b'\x89MCF\r\n\x1a\n'
PNG_MAGIC = b'\x89PNG\r\n\x1a\n'
MODES = {4356: (3, 4, 'RGBA'), 4096: (0, 1, 'L'), 4368: (1, 2, 'LA')}
MAX_BITMAP_BYTES = 64 * 1024 * 1024
MAX_PNG_BYTES = MAX_BITMAP_BYTES + 4 * 1024 * 1024
MAX_IMAGES = 100000
LOOKUP_SHA256 = 'a83bbb518edaf2c338f79e7a126087390a4c6819abe54814477bd042efdc0457'


class ImageError(ValueError):
    pass


def crc(data):
    return struct.pack('<I', zlib.crc32(data) & 0xffffffff)


def exact(stream, size):
    data = stream.read(size)
    if len(data) != size:
        raise ImageError('Truncated image data')
    return data


def open_regular(path):
    if os.path.islink(path):
        raise ImageError('Unexpected linked image file')
    fd = os.open(path, os.O_RDONLY | getattr(os, 'O_NONBLOCK', 0) | getattr(os, 'O_NOFOLLOW', 0))
    if not stat.S_ISREG(os.fstat(fd).st_mode):
        os.close(fd)
        raise ImageError('Expected a regular image file')
    return os.fdopen(fd, 'rb')


def file_hash(path):
    checksum = hashlib.sha256()
    with open_regular(path) as stream:
        for data in iter(lambda: stream.read(1024 * 1024), b''):
            checksum.update(data)
    return checksum.hexdigest()


def bounded_file(path, maximum):
    with open_regular(path) as stream:
        if os.fstat(stream.fileno()).st_size > maximum:
            raise ImageError('Image or manifest exceeds the supported size')
        data = stream.read(maximum + 1)
        if len(data) > maximum:
            raise ImageError('Image or manifest exceeds the supported size')
        return data


def safe_png_path(path):
    if not isinstance(path, type(u'')) and not isinstance(path, str):
        return False
    return bool(path) and len(path) <= 220 and path.lower().endswith('.png') and all(
        part not in ('', '.', '..') and len(part) <= 180 and
        not re.search(r'[\\:\x00-\x1f*?"<>|]', part) and not part.endswith((' ', '.')) and
        not re.match(r'^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?$', part, re.I)
        for part in path.split('/'))


def load_names(lookup, skin, image_map, viewhandler):
    """Use recovered names only against the exact verified factory image-ID map."""
    if not os.path.isfile(lookup) or file_hash(lookup) != LOOKUP_SHA256:
        return {}
    with gzip.open(lookup, 'rb') as stream:
        data = stream.read(8 * 1024 * 1024 + 1)
    if len(data) > 8 * 1024 * 1024:
        raise ImageError('Skin name lookup exceeds its size limit')
    record = json.loads(data.decode('ascii'))['skins'].get(skin)
    if not record or record['imageidmap_sha256'] != file_hash(image_map):
        return {}
    handler = record['viewhandler_sha256']
    if handler and (not os.path.isfile(viewhandler) or file_hash(viewhandler) != handler):
        return {}
    return record['names']


class PngImage(ctypes.Structure):
    # png_image from the public libpng 1.6 simplified API.
    _fields_ = [('opaque', ctypes.c_void_p), ('version', ctypes.c_uint32),
                ('width', ctypes.c_uint32), ('height', ctypes.c_uint32),
                ('format', ctypes.c_uint32), ('flags', ctypes.c_uint32),
                ('colormap_entries', ctypes.c_uint32), ('warning_or_error', ctypes.c_uint32),
                ('message', ctypes.c_char * 64)]


class PngCodec(object):
    def __init__(self):
        self.library = ctypes.CDLL('libpng16.so.16')
        image_pointer = ctypes.POINTER(PngImage)
        self.library.png_image_begin_read_from_memory.argtypes = [image_pointer, ctypes.c_void_p, ctypes.c_size_t]
        self.library.png_image_begin_read_from_memory.restype = ctypes.c_int
        self.library.png_image_finish_read.argtypes = [image_pointer, ctypes.c_void_p, ctypes.c_void_p,
                                                       ctypes.c_int32, ctypes.c_void_p]
        self.library.png_image_finish_read.restype = ctypes.c_int
        self.library.png_image_write_to_file.argtypes = [image_pointer, ctypes.c_char_p, ctypes.c_int,
                                                        ctypes.c_void_p, ctypes.c_int32, ctypes.c_void_p]
        self.library.png_image_write_to_file.restype = ctypes.c_int
        self.library.png_image_free.argtypes = [image_pointer]
        self.library.png_image_free.restype = None

    def decode(self, data, width, height, mode):
        if not data.startswith(PNG_MAGIC):
            raise ImageError('Expected a PNG')
        image = PngImage()
        image.version = 1
        try:
            if not self.library.png_image_begin_read_from_memory(ctypes.byref(image), data, len(data)):
                raise ImageError('Invalid PNG: ' + image.message.decode('utf-8', 'replace'))
            if (image.width, image.height) != (width, height):
                raise ImageError('Keep the original image resolution')
            image.format = MODES[mode][0]
            pixels = ctypes.create_string_buffer(width * height * MODES[mode][1])
            if not self.library.png_image_finish_read(ctypes.byref(image), None, pixels, 0, None):
                raise ImageError('Could not decode PNG: ' + image.message.decode('utf-8', 'replace'))
            return pixels.raw
        finally:
            self.library.png_image_free(ctypes.byref(image))

    def encode(self, destination, pixels, width, height, mode):
        if os.path.lexists(destination) and (os.path.islink(destination) or not os.path.isfile(destination)):
            raise ImageError('Unexpected destination image')
        fd, temporary = tempfile.mkstemp(prefix='.hmiplus-image-', dir=os.path.dirname(destination))
        os.close(fd)
        image = PngImage()
        image.version, image.width, image.height, image.format = 1, width, height, MODES[mode][0]
        try:
            path = temporary if isinstance(temporary, bytes) else temporary.encode('utf-8')
            if not self.library.png_image_write_to_file(ctypes.byref(image), path, 0, pixels, 0, None):
                raise ImageError('Could not encode PNG: ' + image.message.decode('utf-8', 'replace'))
            os.chmod(temporary, 0o644)
            with open(temporary, 'rb') as stream:
                os.fsync(stream.fileno())
            os.rename(temporary, destination)
        finally:
            self.library.png_image_free(ctypes.byref(image))
            if os.path.exists(temporary):
                os.unlink(temporary)


class ImageArchive(object):
    """Read and validate the native header/TOC and individual compressed IMG chunks."""
    def __init__(self, path):
        self.stream = open_regular(path)
        try:
            self.header = exact(self.stream, 48)
            if self.header[:8] != MCF_MAGIC or self.header[16:20] != crc(self.header[:16]):
                raise ImageError('Invalid MCF header')
            toc_tag, toc_id, format_size, packed_size, raw_size, compression = struct.unpack('<4s5I', self.header[20:44])
            if (toc_tag, toc_id, format_size, compression) != (b'TOC ', 0, 4, 0) or packed_size != raw_size or self.header[44:48] != crc(self.header[20:44]):
                raise ImageError('Unsupported MCF TOC')
            count_bytes = exact(self.stream, 4)
            count = struct.unpack('<I', count_bytes)[0]
            if not 0 < count <= MAX_IMAGES or packed_size != count * 16:
                raise ImageError('Invalid MCF image count')
            index = exact(self.stream, packed_size)
            if exact(self.stream, 4) != crc(count_bytes + index):
                raise ImageError('Invalid MCF TOC checksum')
            self.entries = []
            offset = self.stream.tell()
            seen = set()
            for position in range(count):
                tag, identity, start, length = struct.unpack_from('<4sIII', index, position * 16)
                if tag != b'IMG ' or identity in seen or start != offset or length < 40 or length > MAX_PNG_BYTES or length % 4:
                    raise ImageError('Invalid or unsupported MCF image entry')
                self.entries.append((identity, start, length))
                seen.add(identity)
                offset += length
            if offset != os.fstat(self.stream.fileno()).st_size:
                raise ImageError('MCF file length differs from its TOC')
        except Exception:
            self.stream.close()
            raise

    def __enter__(self):
        return self

    def __exit__(self, *args):
        self.stream.close()

    def chunk(self, entry):
        identity, offset, length = entry
        self.stream.seek(offset)
        data = exact(self.stream, length)
        tag, identifier, format_size, packed_size, raw_size, compression = struct.unpack_from('<4s5I', data)
        if (tag, identifier, format_size, compression) != (b'IMG ', identity, 8, 1) or length != packed_size + 40 or packed_size % 4:
            raise ImageError('Unsupported MCF image chunk %d' % identity)
        if crc(data[:24]) != data[24:28] or crc(data[28:-4]) != data[-4:]:
            raise ImageError('Invalid MCF image checksum %d' % identity)
        width, height, mode, flags = struct.unpack_from('<4H', data, 28)
        if mode not in MODES or not width or not height or not 0 < raw_size <= MAX_BITMAP_BYTES or raw_size != width * height * MODES[mode][1]:
            raise ImageError('Unsupported MCF image dimensions or format %d' % identity)
        return data, (identity, width, height, mode, flags, raw_size)

    @staticmethod
    def pixels(chunk, raw_size):
        try:
            decoder = zlib.decompressobj()
            data = decoder.decompress(chunk[36:-4] + b'END', raw_size + 1)
            if (len(data) != raw_size or decoder.unconsumed_tail or not decoder.unused_data.endswith(b'END') or
                    len(decoder.unused_data) > 6 or decoder.unused_data[:-3].strip(b'\0')):
                raise ImageError('Invalid MCF pixel data')
            return data
        except zlib.error:
            raise ImageError('Invalid MCF image compression')

    @staticmethod
    def replace_pixels(chunk, pixels):
        packed = zlib.compress(pixels)
        packed += b'\0' * (-len(packed) % 4)
        header = chunk[:12] + struct.pack('<3I', len(packed), len(pixels), 1)
        payload = chunk[28:36] + packed
        return header + crc(header) + payload + crc(payload)


def export_images(archive_path, skin, map_hash, names, resolve, progress=None):
    """Export exactly one editable file per physical IMG ID, retaining alias evidence."""
    codec = PngCodec()
    records, used = [], set()
    archive_hash = file_hash(archive_path)
    with ImageArchive(archive_path) as archive:
        total = len(archive.entries)
        if progress is not None:
            progress(0, total)
        for done, entry in enumerate(archive.entries, 1):
            chunk, info = archive.chunk(entry)
            identity, width, height, mode, flags, size = info
            name = names.get(str(identity), {})
            relative = name.get('path', '')
            if not safe_png_path(relative) or relative.lower() in used:
                relative = '_by_id/%05d.png' % identity
                name = {}
            if relative.lower() in used:
                raise ImageError('Duplicate exported PNG filename')
            used.add(relative.lower())
            destination = resolve(relative)
            codec.encode(destination, archive.pixels(chunk, size), width, height, mode)
            records.append(dict(id=identity, width=width, height=height, mode=mode, flags=flags,
                                format=MODES[mode][2], path=relative, png_sha256=file_hash(destination),
                                name_evidence=name.get('evidence', 'physical bitmap ID'), aliases=name.get('aliases', [])))
            if progress is not None:
                progress(done, total)
    if file_hash(archive_path) != archive_hash:
        raise ImageError('MCF changed during export')
    return dict(schema=1, skin=skin, imageidmap_sha256=map_hash, archive_sha256=archive_hash, images=records)


def plan_import(archive_path, skin, map_hash, manifest_path, resolve, exported_map_hash=None, progress=None):
    """Compare edited PNGs with the currently installed images without modifying the skin."""
    manifest = json.loads(bounded_file(manifest_path, 16 * 1024 * 1024).decode('utf-8'))
    if (not isinstance(manifest, dict) or manifest.get('schema') != 1 or manifest.get('skin') != skin or
            manifest.get('imageidmap_sha256') not in (map_hash, exported_map_hash or map_hash)):
        raise ImageError('Export does not match the selected skin or its image map')
    rows = manifest.get('images')
    if not isinstance(rows, list) or not 0 < len(rows) <= MAX_IMAGES:
        raise ImageError('Invalid image manifest')
    by_id, paths = {}, set()
    for row in rows:
        if not isinstance(row, dict):
            raise ImageError('Invalid image manifest record')
        identity, relative = row['id'], row['path']
        if identity in by_id or not safe_png_path(relative) or relative.lower() in paths:
            raise ImageError('Duplicate or invalid image manifest entry')
        by_id[identity] = row
        paths.add(relative.lower())
    archive_hash = file_hash(archive_path)
    same_archive = archive_hash == manifest.get('archive_sha256')
    codec = None
    changes = {}
    with ImageArchive(archive_path) as archive:
        if set(by_id) != {entry[0] for entry in archive.entries}:
            raise ImageError('Export image IDs do not match installed MCF')
        total = len(archive.entries)
        if progress is not None:
            progress(0, total)
        for done, entry in enumerate(archive.entries, 1):
            chunk, info = archive.chunk(entry)
            identity, width, height, mode, flags, size = info
            row = by_id[identity]
            if (row['width'], row['height'], row['mode'], row['flags']) != (width, height, mode, flags):
                raise ImageError('Export image metadata differs from installed MCF')
            path = resolve(row['path'])
            data = bounded_file(path, MAX_PNG_BYTES)
            fingerprint = hashlib.sha256(data).hexdigest()
            if same_archive and fingerprint == row.get('png_sha256'):
                if progress is not None:
                    progress(done, total)
                continue
            if codec is None:
                codec = PngCodec()
            try:
                pixels = codec.decode(data, width, height, mode)
                if pixels != archive.pixels(chunk, size):
                    changes[identity] = (path, fingerprint)
            except ImageError as error:
                raise ImageError(row['path'] + ': ' + str(error))
            if progress is not None:
                progress(done, total)
    return archive_hash, changes


def rebuild_images(archive_path, destination, archive_hash, changes, progress=None):
    """Stream a rebuilt MCF, preserving all unchanged native chunks and metadata."""
    if file_hash(archive_path) != archive_hash:
        raise ImageError('Installed image archive changed before import')
    codec = PngCodec() if changes else None
    with ImageArchive(archive_path) as archive, open(destination, 'wb') as output:
        index_size = 4 + 16 * len(archive.entries)
        output.write(archive.header)
        output.write(b'\0' * (index_size + 4))
        index = [struct.pack('<I', len(archive.entries))]
        total = len(archive.entries)
        if progress is not None:
            progress(0, total)
        for done, entry in enumerate(archive.entries, 1):
            chunk, info = archive.chunk(entry)
            identity, width, height, mode, flags, size = info
            if identity in changes:
                path, expected = changes[identity]
                data = bounded_file(path, MAX_PNG_BYTES)
                if hashlib.sha256(data).hexdigest() != expected:
                    raise ImageError('USB image changed during import: ' + path)
                chunk = archive.replace_pixels(chunk, codec.decode(data, width, height, mode))
            index.append(struct.pack('<4sIII', b'IMG ', identity, output.tell(), len(chunk)))
            output.write(chunk)
            if progress is not None:
                progress(done, total)
        output.seek(48)
        toc = b''.join(index)
        output.write(toc + crc(toc))
        output.flush()
        os.fsync(output.fileno())
    with ImageArchive(destination) as rebuilt:
        for entry in rebuilt.entries:
            rebuilt.chunk(entry)
