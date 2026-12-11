import socket, struct, sys
def pkt(i, t, body): b = body.encode() + b"\x00\x00"; return struct.pack("<iii", len(b) + 8, i, t) + b
def rcon(cmd, host="127.0.0.1", port=25575, pw="pulsebench"):
    s = socket.create_connection((host, port), timeout=60)
    s.sendall(pkt(1, 3, pw)); s.recv(4096)
    s.sendall(pkt(2, 2, cmd))
    n = struct.unpack("<i", s.recv(4))[0]; data = b""
    while len(data) < n: data += s.recv(n - len(data))
    s.close(); return data[8:-2].decode(errors="replace")
if __name__ == "__main__": print(rcon(" ".join(sys.argv[1:])))
