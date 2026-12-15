"""Read members of a remote zip (APK) with HTTP Range requests, without downloading it all."""
import io, urllib.request, zipfile

UA = {"User-Agent": "xingxuan-catalog-builder"}


class RangeFile(io.RawIOBase):
    BLOCK = 128 * 1024

    def __init__(self, url):
        req = urllib.request.Request(url, headers={**UA, "Range": "bytes=0-0"})
        with urllib.request.urlopen(req, timeout=60) as r:
            self.url = r.geturl()  # follow GitHub's redirect once
            cr = r.headers.get("Content-Range")
            if not cr:
                raise IOError("server ignores Range")
            self.size = int(cr.split("/")[-1])
        self.pos = 0
        self.cache = {}
        self.requests = 0

    def seekable(self):
        return True

    def readable(self):
        return True

    def tell(self):
        return self.pos

    def seek(self, off, whence=0):
        self.pos = {0: off, 1: self.pos + off, 2: self.size + off}[whence]
        return self.pos

    def _block(self, i):
        if i not in self.cache:
            start = i * self.BLOCK
            end = min(start + self.BLOCK, self.size) - 1
            req = urllib.request.Request(self.url, headers={**UA, "Range": f"bytes={start}-{end}"})
            with urllib.request.urlopen(req, timeout=120) as r:
                self.cache[i] = r.read()
            self.requests += 1
        return self.cache[i]

    def read(self, n=-1):
        if n is None or n < 0:
            n = self.size - self.pos
        n = max(0, min(n, self.size - self.pos))
        out = bytearray()
        while len(out) < n:
            i, o = divmod(self.pos, self.BLOCK)
            chunk = self._block(i)[o:o + (n - len(out))]
            if not chunk:
                break
            out += chunk
            self.pos += len(chunk)
        return bytes(out)

    def readinto(self, b):
        data = self.read(len(b))
        b[:len(data)] = data
        return len(data)


def open_remote_zip(url):
    f = RangeFile(url)
    return zipfile.ZipFile(f), f
