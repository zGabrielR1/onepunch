package main

import (
	"encoding/json"
	"errors"
	"io"
	"io/fs"
	"log"
	"mime"
	"net"
	"net/http"
	"net/netip"
	"path"
	"slices"
	"strings"
)

const maxBody = 8 << 20

type syncRequest struct {
	Contract int   `json:"contract"`
	Revision int64 `json:"revision"` // sent by version 1, not used
	Records
}

type syncResponse struct {
	Contract int   `json:"contract"`
	Revision int64 `json:"revision"`
	Records
}

// newHandler serves the API and, when web is not nil, the built web app.
func newHandler(store *Store, catalog []byte, web fs.FS, hosts []string) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/health", func(w http.ResponseWriter, _ *http.Request) {
		reply(w, http.StatusOK, map[string]any{"ok": true, "service": "onepunch", "version": formatVersion})
	})
	mux.HandleFunc("GET /api/exercises", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json; charset=utf-8")
		w.Header().Set("Cache-Control", "no-cache")
		w.Write(catalog)
	})
	mux.HandleFunc("POST /api/sync", func(w http.ResponseWriter, r *http.Request) { handleSync(store, w, r) })
	mux.HandleFunc("/api/", func(w http.ResponseWriter, _ *http.Request) {
		fail(w, http.StatusNotFound, "Este endereço não existe na API.")
	})
	if web != nil {
		mux.Handle("/", serveWeb(web))
	}

	// Browsers send these requests from other sites too, so both checks run first.
	protected := http.NewCrossOriginProtection()
	protected.SetDenyHandler(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		fail(w, http.StatusForbidden, "Este servidor não aceita pedidos de outros sites.")
	}))
	inner := protected.Handler(mux)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		head := w.Header()
		head.Set("X-Content-Type-Options", "nosniff")
		head.Set("Referrer-Policy", "no-referrer")
		head.Set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
		if !localHost(r.Host, hosts) {
			fail(w, http.StatusForbidden, "Este nome de servidor não foi liberado. Use o IP ou inicie o servidor com -host.")
			return
		}
		inner.ServeHTTP(w, r)
	})
}

// localHost stops a public site from pointing its own name at this server and
// reading the data through the visitor's browser. Public names need -host.
func localHost(host string, allowed []string) bool {
	if name, _, err := net.SplitHostPort(host); err == nil {
		host = name
	}
	host = strings.ToLower(strings.TrimSuffix(strings.Trim(host, "[]"), "."))
	if _, err := netip.ParseAddr(host); err == nil {
		return true
	}
	if !strings.Contains(host, ".") || slices.Contains(allowed, host) {
		return host != ""
	}
	return slices.ContainsFunc([]string{".localhost", ".local", ".lan", ".home.arpa", ".internal"}, func(suffix string) bool {
		return strings.HasSuffix(host, suffix)
	})
}

func handleSync(store *Store, w http.ResponseWriter, r *http.Request) {
	if kind, _, err := mime.ParseMediaType(r.Header.Get("Content-Type")); err != nil || kind != "application/json" {
		fail(w, http.StatusUnsupportedMediaType, "Envie os dados como JSON.")
		return
	}
	var request syncRequest
	decoder := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxBody))
	decoder.DisallowUnknownFields()
	err := decoder.Decode(&request)
	if err == nil {
		// Anything after the first document would be silently ignored otherwise.
		if _, err = decoder.Token(); err == io.EOF {
			err = nil
		} else if err == nil {
			err = errors.New("more than one document")
		}
	}
	var tooLarge *http.MaxBytesError
	switch {
	case errors.As(err, &tooLarge):
		fail(w, http.StatusRequestEntityTooLarge, "Os dados passam do limite de 8 MB.")
		return
	case err != nil:
		fail(w, http.StatusBadRequest, "O servidor não reconheceu os dados enviados.")
		return
	case request.Contract > formatVersion:
		fail(w, http.StatusBadRequest, "O app é mais novo que o servidor. Atualize o servidor.")
		return
	}
	state, err := store.Sync(request.Records, request.Contract)
	switch {
	case errors.Is(err, errInvalid):
		fail(w, http.StatusBadRequest, "O servidor recusou os dados: "+detail(err)+". Nada foi salvo.")
	case errors.Is(err, errConflict):
		fail(w, http.StatusConflict, "O treino "+detail(err)+" já existe no servidor com conteúdo diferente. Nada foi salvo.")
	case err != nil:
		log.Printf("sync: %v", err)
		fail(w, http.StatusInternalServerError, "O servidor não conseguiu salvar. Nada mudou.")
	default:
		reply(w, http.StatusOK, syncResponse{Contract: formatVersion, Revision: state.Revision, Records: state.Records})
	}
}

// detail drops the kind of error, which the status already tells.
func detail(err error) string {
	_, text, _ := strings.Cut(err.Error(), ": ")
	return text
}

func reply(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	json.NewEncoder(w).Encode(value)
}

func fail(w http.ResponseWriter, status int, message string) {
	reply(w, status, map[string]string{"error": message})
}

func serveWeb(web fs.FS) http.Handler {
	files := http.FileServerFS(web)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			w.Header().Set("Allow", "GET, HEAD")
			fail(w, http.StatusMethodNotAllowed, "Este endereço só pode ser lido.")
			return
		}
		name := strings.TrimPrefix(path.Clean(r.URL.Path), "/")
		if strings.HasPrefix(name, "assets/") {
			// These names change with their content.
			w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
		} else {
			w.Header().Set("Cache-Control", "no-cache")
		}
		if _, err := fs.Stat(web, name); name != "" && err != nil {
			if path.Ext(name) != "" {
				w.Header().Set("Cache-Control", "no-store")
				http.NotFound(w, r)
				return
			}
			// Bookmarks from version 1 had paths; the app itself starts at the root.
			http.ServeFileFS(w, r, web, "index.html")
			return
		}
		files.ServeHTTP(w, r)
	})
}
