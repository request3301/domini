package main

import (
	"github.com/miekg/dns"
	"io"
	"net"
	"testing"
	"time"
)

func TestBoundaries(t *testing.T) {
	r := newRouter([]string{"example.org", "api.test.net"}, nil)
	for host, want := range map[string]bool{"example.org": true, "www.sub.example.org": true, "badexample.org": false, "example.org.attacker.net": false, "test.net": false, "api.test.net": true} {
		if r.selected(host) != want {
			t.Error(host)
		}
	}
}
func TestMapping(t *testing.T) {
	r := newRouter([]string{"example.org"}, nil)
	ask := func(host string, kind uint16) *dns.Msg { return r.answer(new(dns.Msg).SetQuestion(host, kind), "udp") }
	a := ask("Example.ORG.", dns.TypeA).Answer[0].(*dns.A).A
	if a.String() == "198.18.0.1" || !a.Equal(r.assign("example.org")) || a.Equal(r.assign("sub.example.org")) || r.hosts[a.String()] != "example.org" {
		t.Fatal(a)
	}
	for _, kind := range []uint16{dns.TypeAAAA, dns.TypeHTTPS, dns.TypeSVCB} {
		if len(ask("example.org.", kind).Answer) != 0 {
			t.Error(kind)
		}
	}
}
func TestHalfClose(t *testing.T) {
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	pair := func() (net.Conn, net.Conn) {
		a, e := net.Dial("tcp", listener.Addr().String())
		if e != nil {
			t.Fatal(e)
		}
		b, e := listener.Accept()
		if e != nil {
			t.Fatal(e)
		}
		for _, c := range []net.Conn{a, b} {
			c.SetDeadline(time.Now().Add(3 * time.Second))
			t.Cleanup(func() { c.Close() })
		}
		return a, b
	}
	client, left := pair()
	server, right := pair()
	go copyStream(right, left)
	go copyStream(left, right)
	client.Write([]byte("request"))
	client.(*net.TCPConn).CloseWrite()
	if b, e := io.ReadAll(server); e != nil || string(b) != "request" {
		t.Fatal(string(b), e)
	}
	server.Write([]byte("response"))
	server.(*net.TCPConn).CloseWrite()
	if b, e := io.ReadAll(client); e != nil || string(b) != "response" {
		t.Fatal(string(b), e)
	}
}

func TestOpenAIRoutes(t *testing.T) {
	r := newRouter(domainSuffixes(), nil)
	for _, host := range []string{
		"openai.com",
		"api.openai.com",
		"auth.openai.com",
		"platform.openai.com",
		"chatgpt.com",
		"ws.chatgpt.com",
		"cdn.oaistatic.com",
		"files.oaiusercontent.com",
		"cdn.openaimerge.com",
		"sora.com",
		"deep.test.auth.openai.com",
		"o33249.ingest.sentry.io",
	} {
		if !r.selected(host) {
			t.Errorf("missing route for %s", host)
		}
	}
	for _, host := range []string{
		"notopenai.com",
		"openai.com.example.net",
		"chatgpt.com.example.org",
		"stripe.com",
		"challenges.cloudflare.com",
		"other.livekit.cloud",
		"other.ingest.sentry.io",
		"other.webpubsub.azure.com",
		"chatgpt-async-webps-prod-fake.other.webpubsub.azure.com",
		"unrelated.blob.core.windows.net",
	} {
		if r.selected(host) {
			t.Errorf("unexpected route for %s", host)
		}
	}
}
