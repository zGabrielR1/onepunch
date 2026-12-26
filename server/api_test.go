package main

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"testing/fstest"
	"time"
)

func newTestServer(t *testing.T) http.Handler {
	web := fstest.MapFS{
		"index.html":      {Data: []byte("<html>app</html>")},
		"sw.js":           {Data: []byte("worker")},
		"assets/app-1.js": {Data: []byte("script")},
	}
	return newHandler(open(t, filepath.Join(t.TempDir(), "state.json")), []byte(`[{"id":"squat"}]`), web, []string{"treino.example.com"})
}

func request(handler http.Handler, method, path, body string, edit ...func(*http.Request)) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, "http://127.0.0.1:8097"+path, strings.NewReader(body))
	if body != "" {
		r.Header.Set("Content-Type", "application/json")
	}
	for _, change := range edit {
		change(r)
	}
	w := httptest.NewRecorder()
	handler.ServeHTTP(w, r)
	return w
}

const oneWorkout = `{"contract":2,"routines":[],"exercises":[],"workouts":[{"id":"w","routineId":null,"title":"Pernas","startedAt":1,"endedAt":2,"updatedAt":2,"note":"","sets":[{"id":"s","exerciseId":"squat","weight":22.5,"reps":8,"done":true}]}]}`

func TestSyncStatusCodes(t *testing.T) {
	server := newTestServer(t)
	for _, c := range []struct {
		name, body string
		status     int
	}{
		{"valid", oneWorkout, 200},
		{"again", oneWorkout, 200},
		{"version 1 client", `{"routines":[],"workouts":[],"revision":3}`, 200},
		{"changed history", strings.Replace(oneWorkout, "22.5", "25", 1), 409},
		{"breaks a limit", strings.Replace(strings.Replace(oneWorkout, `"id":"w"`, `"id":"w2"`, 1), "22.5", "2001", 1), 400},
		{"not JSON", "{broken", 400},
		{"two documents", oneWorkout + oneWorkout, 400},
		{"unknown field", `{"contract":2,"active":{}}`, 400},
		{"fraction of a rep", strings.Replace(oneWorkout, `"reps":8`, `"reps":8.5`, 1), 400},
		{"newer client", `{"contract":3}`, 400},
		{"too large", `{"contract":2,"routines":[` + strings.Repeat(" ", maxBody) + `]}`, 413},
	} {
		w := request(server, "POST", "/api/sync", c.body)
		if w.Code != c.status {
			t.Errorf("%s: got %d, want %d: %s", c.name, w.Code, c.status, w.Body)
		}
		var answer struct {
			Error    string
			Workouts []Workout
		}
		if err := json.Unmarshal(w.Body.Bytes(), &answer); err != nil {
			t.Errorf("%s: %v", c.name, err)
		}
		if (w.Code == 200) == (answer.Error != "") || (w.Code == 200 && len(answer.Workouts) != 1) {
			t.Errorf("%s: got %s", c.name, w.Body)
		}
		if w.Header().Get("Cache-Control") != "no-store" {
			t.Errorf("%s: personal data could be cached", c.name)
		}
	}
	plain := request(server, "POST", "/api/sync", oneWorkout, func(r *http.Request) { r.Header.Set("Content-Type", "text/plain") })
	if plain.Code != 415 {
		t.Errorf("plain text: got %d", plain.Code)
	}
}

func TestEmptyCollectionsAreLists(t *testing.T) {
	w := request(newTestServer(t), "POST", "/api/sync", `{"contract":2}`)
	if want := `{"contract":2,"revision":0,"routines":[],"workouts":[],"exercises":[]}`; strings.TrimSpace(w.Body.String()) != want {
		t.Fatalf("got %s", w.Body)
	}
}

func TestOtherSitesCannotReachTheData(t *testing.T) {
	server := newTestServer(t)
	for host, status := range map[string]int{
		"127.0.0.1:8097": 200, "[::1]:8097": 200, "192.168.0.10": 200, "localhost:8097": 200, "pc": 200, "pc.local": 200, "PC.LAN:80": 200,
		"casa.home.arpa": 200, "treino.example.com": 200, "Treino.Example.com:443": 200, "evil.example.com": 403, "127.0.0.1.evil.com": 403, "": 403,
	} {
		w := request(server, "GET", "/api/health", "", func(r *http.Request) { r.Host = host })
		if w.Code != status {
			t.Errorf("host %q: got %d, want %d", host, w.Code, status)
		}
	}
	cross := request(server, "POST", "/api/sync", oneWorkout, func(r *http.Request) { r.Header.Set("Origin", "https://evil.example.com") })
	if cross.Code != 403 {
		t.Errorf("a request from another site got %d", cross.Code)
	}
	same := request(server, "POST", "/api/sync", oneWorkout, func(r *http.Request) { r.Header.Set("Origin", "http://127.0.0.1:8097") })
	if same.Code != 200 {
		t.Errorf("a request from the app itself got %d", same.Code)
	}
}

func TestWebAppAndAPIShareTheServer(t *testing.T) {
	server := newTestServer(t)
	for path, want := range map[string]struct {
		status      int
		body, cache string
	}{
		"/":                {200, "<html>app</html>", "no-cache"},
		"/historico":       {200, "<html>app</html>", "no-cache"},
		"/sw.js":           {200, "worker", "no-cache"},
		"/assets/app-1.js": {200, "script", "public, max-age=31536000, immutable"},
		"/assets/gone.js":  {404, "404 page not found\n", "no-store"},
		"/api/exercises":   {200, `[{"id":"squat"}]`, "no-cache"},
		"/api/health":      {200, `{"ok":true,"service":"onepunch","version":2}` + "\n", "no-store"},
		"/api/nope":        {404, `{"error":"Este endereço não existe na API."}` + "\n", "no-store"},
	} {
		w := request(server, "GET", path, "")
		if w.Code != want.status || w.Body.String() != want.body || w.Header().Get("Cache-Control") != want.cache {
			t.Errorf("%s: got %d %q %q", path, w.Code, w.Body, w.Header().Get("Cache-Control"))
		}
		if !strings.Contains(w.Header().Get("Content-Security-Policy"), "default-src 'self'") || w.Header().Get("X-Content-Type-Options") != "nosniff" {
			t.Errorf("%s: missing protection headers", path)
		}
	}
}

func TestTheWebAppIsReadOnly(t *testing.T) {
	server := newTestServer(t)
	for method, status := range map[string]int{"GET": 200, "HEAD": 200, "POST": 405, "DELETE": 405} {
		if w := request(server, method, "/", ""); w.Code != status {
			t.Errorf("%s /: got %d, want %d", method, w.Code, status)
		}
	}
}

func TestServerStopsCleanly(t *testing.T) {
	folder := t.TempDir()
	catalog := filepath.Join(folder, "catalog.json")
	os.WriteFile(catalog, []byte(`[{"id":"squat"}]`), 0o600)
	ctx, cancel := context.WithCancel(t.Context())
	done := make(chan error, 1)
	go func() { done <- run(ctx, "127.0.0.1:0", filepath.Join(folder, "state.json"), catalog, "", nil) }()
	time.Sleep(50 * time.Millisecond)
	cancel()
	select {
	case err := <-done:
		if err != nil {
			t.Fatal(err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("still running")
	}
}
