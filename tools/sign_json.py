#!/usr/bin/env python3
"""Sign / verify the JSON files the TV reads through CDNs (catalog/catalog.json, update/latest.json).

Format (see SignedJson.kt):  {"sig":"<base64 DER ECDSA P-256 SHA-256>",<original JSON after its opening "{">
The signed message is the original JSON, byte for byte.

  python3 tools/sign_json.py catalog/catalog.json ...        # sign in place (replaces an existing signature)
  python3 tools/sign_json.py --verify catalog/catalog.json   # check against the keys the app trusts

Private key: $CATALOG_SIGNING_KEY (the PEM text; GitHub Actions secret), else ~/.xingxuan/catalog-signing.pem.
Every signature is checked against the public keys in SignedJson.kt before the file is written, so a wrong key
can't publish a catalog every TV would reject. Uses the openssl CLI only (no pip packages).
"""
import base64, os, re, subprocess, sys, tempfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
KOTLIN = os.path.join(ROOT, "app/src/main/java/com/xingxuan/tv/data/SignedJson.kt")
KEY_FILE = os.path.expanduser("~/.xingxuan/catalog-signing.pem")
PREFIX = b'{"sig":"'


def split(data):
    """(signature or None, original JSON bytes)."""
    if not data.startswith(PREFIX):
        return None, data
    end = data.index(b'"', len(PREFIX))
    if data[end + 1:end + 2] != b",":
        raise ValueError("malformed signature")
    return base64.b64decode(data[len(PREFIX):end]), b"{" + data[end + 2:]


def unsigned(data):
    """The original JSON of a signed or unsigned file (bytes)."""
    return split(data)[1]


def trusted_keys():
    keys = re.findall(r'"(MF[A-Za-z0-9+/=]{80,})"', open(KOTLIN).read())
    if not keys:
        sys.exit(f"no public keys found in {KOTLIN}")
    return keys


def have_key():
    return bool(os.environ.get("CATALOG_SIGNING_KEY")) or os.path.exists(KEY_FILE)


def _verify(message, sig, tmp):
    msg, sigf = os.path.join(tmp, "m"), os.path.join(tmp, "s")
    open(msg, "wb").write(message)
    open(sigf, "wb").write(sig)
    for i, k in enumerate(trusted_keys()):
        pub = os.path.join(tmp, f"k{i}.pem")
        open(pub, "w").write("-----BEGIN PUBLIC KEY-----\n" + k + "\n-----END PUBLIC KEY-----\n")
        r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub, "-signature", sigf, msg], capture_output=True)
        if r.returncode == 0:
            return True
    return False


def sign_bytes(data):
    """Signed form of [data] (an unsigned or signed JSON object)."""
    message = unsigned(data)
    if not message.startswith(b"{") or message.startswith(b"{}"):
        raise ValueError("not a non-empty JSON object")
    with tempfile.TemporaryDirectory() as tmp:
        key = os.path.join(tmp, "key.pem")
        if os.environ.get("CATALOG_SIGNING_KEY"):
            fd = os.open(key, os.O_WRONLY | os.O_CREAT, 0o600)
            os.write(fd, os.environ["CATALOG_SIGNING_KEY"].strip().encode() + b"\n")
            os.close(fd)
        elif os.path.exists(KEY_FILE):
            key = KEY_FILE
        else:
            raise SystemExit(f"no signing key: set CATALOG_SIGNING_KEY or put it at {KEY_FILE}")
        msg = os.path.join(tmp, "m")
        open(msg, "wb").write(message)
        r = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key, msg], capture_output=True)
        if r.returncode != 0:
            raise SystemExit("openssl failed to sign: " + r.stderr.decode(errors="replace").strip())
        sig = r.stdout
        if not _verify(message, sig, tmp):
            raise SystemExit("this key is not one the app trusts (SignedJson.KEYS); nothing written")
    return PREFIX + base64.b64encode(sig) + b'",' + message[1:]


def sign_file(path):
    data = open(path, "rb").read()
    signed = sign_bytes(data)
    tmp = path + ".tmp"
    open(tmp, "wb").write(signed)
    os.replace(tmp, path)


def verify_file(path):
    sig, message = split(open(path, "rb").read())
    if sig is None:
        return False
    with tempfile.TemporaryDirectory() as tmp:
        return _verify(message, sig, tmp)


def main():
    args = sys.argv[1:]
    if not args:
        sys.exit(__doc__)
    if args[0] == "--verify":
        bad = [p for p in args[1:] if not verify_file(p)]
        for p in args[1:]:
            print(("签名有效  " if p not in bad else "签名无效  ") + p)
        sys.exit(1 if bad else 0)
    for p in args:
        sign_file(p)
        print("已签名  " + p)


if __name__ == "__main__":
    main()
