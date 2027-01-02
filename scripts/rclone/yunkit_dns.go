// YunKit (云匣) addition: Android has no /etc/resolv.conf, so Go's pure resolver would ask
// 127.0.0.1:53 and fail. Use the DNS servers the app passes in YUNKIT_DNS (comma separated),
// falling back to public resolvers.
package main

import (
	"context"
	"net"
	"os"
	"strings"
	"time"
)

func init() {
	servers := []string{}
	for _, s := range strings.Split(os.Getenv("YUNKIT_DNS"), ",") {
		s = strings.TrimSpace(s)
		if s == "" {
			continue
		}
		if _, _, err := net.SplitHostPort(s); err != nil {
			s = net.JoinHostPort(s, "53")
		}
		servers = append(servers, s)
	}
	servers = append(servers, "223.5.5.5:53", "119.29.29.29:53", "8.8.8.8:53", "1.1.1.1:53")
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			d := net.Dialer{Timeout: 4 * time.Second}
			var last error
			for _, s := range servers {
				c, err := d.DialContext(ctx, network, s)
				if err == nil {
					return c, nil
				}
				last = err
			}
			return nil, last
		},
	}
}
