//go:build !unix

package main

import "os"

// lockFile cannot lock here, so it only marks that a server uses this data.
func lockFile(path string) (*os.File, error) {
	return os.OpenFile(path, os.O_CREATE|os.O_RDWR, 0o600)
}
