// Command onepunch is the personal sync server: one person, one process, one file.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io/fs"
	"log"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"
)

func main() {
	addr := flag.String("addr", "127.0.0.1:8097", "address to listen on; there are no accounts, so keep it on a private network")
	data := flag.String("data", "data/state.json", "data file")
	catalog := flag.String("catalog", "../shared/catalog.json", "built-in exercises")
	web := flag.String("web", "../web/dist", "built web app; empty serves only the API")
	var hosts []string
	flag.Func("host", "public host name that may reach this server; can be repeated", func(name string) error {
		hosts = append(hosts, strings.ToLower(name))
		return nil
	})
	flag.Parse()

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	if err := run(ctx, *addr, *data, *catalog, *web, hosts); err != nil {
		log.Fatal(err)
	}
}

func run(ctx context.Context, addr, data, catalogPath, webPath string, hosts []string) error {
	catalog, err := os.ReadFile(catalogPath)
	if err != nil {
		return err
	}
	builtIn, err := exerciseIDs(catalog)
	if err != nil {
		return fmt.Errorf("%s: %w", catalogPath, err)
	}
	store, err := OpenStore(data, builtIn)
	if err != nil {
		return err
	}
	defer store.Close()

	var web fs.FS
	if webPath != "" {
		// A root cannot be left, not even through a link inside the folder.
		root, err := os.OpenRoot(webPath)
		if err != nil {
			log.Printf("serving only the API: %v", err)
		} else {
			defer root.Close()
			web = root.FS()
		}
	}
	server := &http.Server{
		Addr:              addr,
		Handler:           newHandler(store, catalog, web, hosts),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       60 * time.Second,
	}
	stopped := make(chan error, 1)
	go func() {
		<-ctx.Done()
		// A sync that is being saved gets to finish.
		limit, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		stopped <- server.Shutdown(limit)
	}()
	log.Printf("listening on http://%s, data in %s", addr, data)
	if err := server.ListenAndServe(); !errors.Is(err, http.ErrServerClosed) {
		return err
	}
	return <-stopped
}

func exerciseIDs(catalog []byte) (map[string]bool, error) {
	var exercises []struct {
		ID string `json:"id"`
	}
	if err := json.Unmarshal(catalog, &exercises); err != nil {
		return nil, err
	}
	ids := map[string]bool{}
	for _, exercise := range exercises {
		ids[exercise.ID] = true
	}
	if len(ids) == 0 {
		return nil, errors.New("no exercises")
	}
	return ids, nil
}
