package main

import (
	"context"
	_ "embed"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"math/rand/v2"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/miekg/dns"
	"github.com/xjasonlyu/tun2socks/v2/core"
	"github.com/xjasonlyu/tun2socks/v2/core/adapter"
	"github.com/xjasonlyu/tun2socks/v2/core/device/fdbased"
	"golang.org/x/sys/unix"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

//go:embed domain-suffixes.txt
var domainList string

func domainSuffixes() []string {
	var domains []string
	for _, line := range strings.Split(domainList, "\n") {
		name := strings.TrimSpace(line)
		if name != "" && !strings.HasPrefix(name, "#") {
			domains = append(domains, name)
		}
	}
	return domains
}

type config struct {
	Private, Public, Server string
}
type router struct {
	offset int
	rules  map[string]bool

	vpn *netstack.Net
	sync.Mutex
	names map[string]string
	hosts map[string]string
}

func newRouter(domains []string, vpn *netstack.Net) *router {
	r := &router{offset: rand.IntN(131069), rules: map[string]bool{}, vpn: vpn, names: map[string]string{}, hosts: map[string]string{}}
	for _, d := range domains {
		r.rules[d] = true
	}
	return r
}

func (r *router) selected(host string) bool {
	for {
		if r.rules[host] {
			return true
		}
		_, rest, ok := strings.Cut(host, ".")
		if !ok {
			return false
		}
		host = rest
	}
}

// Never recycle a synthetic address during a session, even after DNS expiry.
func (r *router) assign(host string) net.IP {
	r.Lock()
	defer r.Unlock()
	if ip, ok := r.names[host]; ok {
		return net.ParseIP(ip)
	}
	if len(r.names) >= 131069 {
		return nil
	}
	// Vary the starting point to reduce collisions with stale answers after reconnect.
	n := 2 + (r.offset+len(r.names))%131069
	ip := net.IPv4(198, 18+byte(n>>16), byte(n>>8), byte(n))
	r.names[host] = ip.String()
	r.hosts[ip.String()] = host
	return ip
}

const resolver = "103.86.96.100:53"

func (r *router) query(q *dns.Msg, network string) (*dns.Msg, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 6*time.Second)
	defer cancel()
	c, err := r.vpn.DialContext(ctx, network, resolver)
	if err != nil {
		return nil, err
	}
	defer c.Close()
	reply, _, err := (&dns.Client{Net: network, Timeout: 6 * time.Second, UDPSize: 4096}).ExchangeWithConn(q, &dns.Conn{Conn: c})
	return reply, err
}

func (r *router) answer(q *dns.Msg, network string) *dns.Msg {
	m := new(dns.Msg).SetReply(q)
	m.RecursionAvailable = true
	if len(q.Question) != 1 {
		m.Rcode = dns.RcodeFormatError
		return m
	}
	item := q.Question[0]
	host := strings.ToLower(strings.TrimSuffix(item.Name, "."))
	if r.selected(host) {
		// Suppress IPv6 and HTTPS address hints that could circumvent the mapping.
		if item.Qtype == dns.TypeA {
			ip := r.assign(host)
			if ip == nil {
				m.Rcode = dns.RcodeServerFailure
				return m
			}
			m.Answer = []dns.RR{&dns.A{Hdr: dns.RR_Header{Name: item.Name, Rrtype: dns.TypeA, Class: dns.ClassINET, Ttl: 5}, A: ip}}
		}
		return m
	}
	if a, err := r.query(q, network); err == nil {
		return a
	}
	m.Rcode = dns.RcodeServerFailure
	return m
}
func (r *router) HandleTCP(c adapter.TCPConn) { go r.handle(c, "tcp") }
func (r *router) HandleUDP(c adapter.UDPConn) { go r.handle(c, "udp") }
func (r *router) handle(c net.Conn, network string) {
	defer c.Close()
	ip, port, _ := net.SplitHostPort(c.LocalAddr().String())
	if ip == "198.18.0.1" && port == "53" {
		d := dns.Conn{Conn: c, UDPSize: 4096}
		for {
			c.SetDeadline(time.Now().Add(20 * time.Second))
			q, err := d.ReadMsg()
			if err != nil || d.WriteMsg(r.answer(q, network)) != nil {
				return
			}
		}
	}
	r.Lock()
	host := r.hosts[ip]
	r.Unlock()
	if host == "" {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	remote, err := r.vpn.DialContext(ctx, network+"4", net.JoinHostPort(host, port))
	if err != nil {
		return
	}
	defer remote.Close()
	if network == "tcp" {
		done := make(chan struct{})
		go func() { copyStream(remote, c); close(done) }()
		copyStream(c, remote)
		<-done
		return
	}
	go relayDatagrams(remote, c)
	relayDatagrams(c, remote)
}

func copyStream(dst, src net.Conn) {
	_, err := io.Copy(dst, src)
	if c, ok := dst.(interface{ CloseWrite() error }); ok && err == nil {
		c.CloseWrite()
		dst.SetReadDeadline(time.Now().Add(2 * time.Minute))
	} else {
		dst.Close()
		src.Close()
	}
}

func relayDatagrams(dst, src net.Conn) {
	defer dst.Close()
	defer src.Close()
	buf := make([]byte, 65535)
	for {
		src.SetReadDeadline(time.Now().Add(2 * time.Minute))
		n, err := src.Read(buf)
		if n > 0 {
			if _, e := dst.Write(buf[:n]); e != nil {
				return
			}
		}
		if err != nil {
			return
		}
	}
}

func check(err error) {
	if err != nil {
		os.Exit(1)
	}
}
func key(s string) []byte {
	k, err := base64.StdEncoding.DecodeString(s)
	check(err)
	if len(k) != 32 {
		os.Exit(1)
	}
	return k
}
func main() {
	// The parent owns the tunnel lifetime and passes secrets only through stdin.
	var cfg config
	check(json.NewDecoder(os.Stdin).Decode(&cfg))
	go func() { io.Copy(io.Discard, os.Stdin); os.Exit(0) }()
	sock, err := net.DialUnix("unix", nil, &net.UnixAddr{Name: "@" + os.Args[1], Net: "unix"})
	check(err)
	oob := make([]byte, unix.CmsgSpace(4))
	_, n, _, _, err := sock.ReadMsgUnix(make([]byte, 1), oob)
	check(err)
	msgs, err := unix.ParseSocketControlMessage(oob[:n])
	check(err)
	if len(msgs) != 1 {
		os.Exit(1)
	}
	fds, err := unix.ParseUnixRights(&msgs[0])
	check(err)
	if len(fds) != 1 {
		os.Exit(1)
	}
	sock.Close()
	link, err := fdbased.Open(strconv.Itoa(fds[0]), 1280, 0)
	check(err)
	tun, vpn, err := netstack.CreateNetTUN([]netip.Addr{netip.MustParseAddr("10.5.0.2")}, []netip.Addr{netip.MustParseAddr("103.86.96.100")}, 1280)
	check(err)
	dev := device.NewDevice(tun, conn.NewDefaultBind(), device.NewLogger(device.LogLevelSilent, ""))
	server, err := netip.ParseAddr(cfg.Server)
	check(err)
	check(dev.IpcSet(fmt.Sprintf("private_key=%x\npublic_key=%x\nendpoint=%s:51820\nallowed_ip=0.0.0.0/0\n", key(cfg.Private), key(cfg.Public), server)))
	check(dev.Up())
	r := newRouter(domainSuffixes(), vpn)
	_, err = core.CreateStack(&core.Config{LinkEndpoint: link, TransportHandler: r})
	check(err)
	fmt.Println("started")
	_, err = r.query(new(dns.Msg).SetQuestion("nordvpn.com.", dns.TypeA), "udp")
	check(err)
	fmt.Println("ready")
	select {}
}
