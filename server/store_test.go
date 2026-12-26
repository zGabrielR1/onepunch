package main

import (
	"errors"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"testing"
)

func open(t *testing.T, path string) *Store {
	t.Helper()
	store, err := OpenStore(path, map[string]bool{"squat": true, "bench-press": true})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { store.Close() })
	return store
}

func routine(id, name string, updatedAt int64) Routine {
	return Routine{ID: id, Name: name, UpdatedAt: updatedAt, Exercises: []Spec{{ExerciseID: "squat", Sets: 3, Reps: 8, RepsMax: 12, RestSeconds: 90, Note: "Banco 4"}}}
}

func workout(id string, weight float64) Workout {
	return Workout{ID: id, Title: "Pernas", StartedAt: 1, EndedAt: 2, UpdatedAt: 2, Sets: []Set{
		{ID: "a", ExerciseID: "squat", Weight: 40, Reps: 8, Done: true, Kind: "warmup"},
		{ID: "b", ExerciseID: "squat", Weight: weight, Reps: 5, Done: true},
	}}
}

func mustSync(t *testing.T, store *Store, in Records) State {
	t.Helper()
	state, err := store.Sync(in, 2)
	if err != nil {
		t.Fatal(err)
	}
	return state
}

func TestRecordsSurviveARestart(t *testing.T) {
	path := filepath.Join(t.TempDir(), "deep", "state.json")
	store := open(t, path)
	own := Exercise{ID: "custom-1", Name: "Remada cavalinho", Muscle: "Costas", Equipment: "Barra", UpdatedAt: 1}
	mine := routine("r", "Pernas", 1)
	mine.Exercises = append(mine.Exercises, Spec{ExerciseID: "custom-1", Sets: 1, Reps: 1})
	mustSync(t, store, Records{Routines: []Routine{mine}, Workouts: []Workout{workout("w", 100)}, Exercises: []Exercise{own}})
	store.Close()

	state := open(t, path).state
	if state.Revision != 1 || !state.Workouts[0].same(workout("w", 100), true) || state.Routines[0].Exercises[0] != mine.Exercises[0] || state.Exercises[0] != own {
		t.Fatalf("got %+v", state)
	}
}

func TestTheRevisionChangesOnlyWithTheRecords(t *testing.T) {
	path := filepath.Join(t.TempDir(), "state.json")
	store := open(t, path)
	in := func() Records {
		return Records{Routines: []Routine{routine("r", "Pernas", 5)}, Workouts: []Workout{workout("w", 100)}}
	}
	mustSync(t, store, in())
	before, _ := os.Stat(path)
	older := Records{Routines: []Routine{routine("r", "Antiga", 4), routine("r2", "Outra", 1)}}
	if state := mustSync(t, store, in()); state.Revision != 1 {
		t.Fatalf("the same records again gave revision %d", state.Revision)
	}
	if after, _ := os.Stat(path); !after.ModTime().Equal(before.ModTime()) {
		t.Fatal("nothing changed, but the file was written")
	}
	state := mustSync(t, store, older)
	if state.Revision != 2 || state.Routines[0].Name != "Pernas" || len(state.Routines) != 2 {
		t.Fatalf("got %+v", state.Routines)
	}
}

func TestHistoryIsNeverReplaced(t *testing.T) {
	store := open(t, filepath.Join(t.TempDir(), "state.json"))
	mustSync(t, store, Records{Workouts: []Workout{workout("w", 100)}})
	_, err := store.Sync(Records{Routines: []Routine{routine("r", "Nova", 9)}, Workouts: []Workout{workout("w", 105)}}, 2)
	if !errors.Is(err, errConflict) {
		t.Fatalf("got %v", err)
	}
	if len(store.state.Routines) != 0 || store.state.Workouts[0].Sets[1].Weight != 100 {
		t.Fatal("a refused sync changed something")
	}
}

func TestAnOlderClientCanStillSync(t *testing.T) {
	store := open(t, filepath.Join(t.TempDir(), "state.json"))
	mustSync(t, store, Records{Workouts: []Workout{workout("w", 100)}})
	old := workout("w", 100)
	old.Sets[0].Kind = ""
	if _, err := store.Sync(Records{Workouts: []Workout{old}}, 0); err != nil {
		t.Fatal(err)
	}
	if store.state.Workouts[0].Sets[0].Kind != "warmup" || store.state.Revision != 1 {
		t.Fatal("the older client removed the warm-up mark")
	}
	if _, err := store.Sync(Records{Workouts: []Workout{old}}, 2); !errors.Is(err, errConflict) {
		t.Fatalf("a current client must match exactly, got %v", err)
	}
}

func TestVersion1FilesAreKeptBeforeTheFirstWrite(t *testing.T) {
	path := filepath.Join(t.TempDir(), "state.json")
	old := `{"routines":[{"id":"r","name":"Pernas","note":"","updatedAt":1,"archived":false,"exercises":[{"exerciseId":"squat","sets":3,"reps":10,"restSeconds":90}]}],"workouts":[],"revision":7}`
	if err := os.WriteFile(path, []byte(old), 0o600); err != nil {
		t.Fatal(err)
	}
	store := open(t, path)
	if store.state.Revision != 7 || store.state.Routines[0].Name != "Pernas" {
		t.Fatalf("got %+v", store.state)
	}
	if raw, _ := os.ReadFile(path); string(raw) != old {
		t.Fatal("opening changed the file")
	}
	state := mustSync(t, store, Records{Workouts: []Workout{workout("w", 60)}})
	if state.Revision != 8 || state.Version != 2 {
		t.Fatalf("got revision %d, version %d", state.Revision, state.Version)
	}
	mustSync(t, store, Records{Workouts: []Workout{workout("w2", 60)}})
	if raw, _ := os.ReadFile(path + ".v1"); string(raw) != old {
		t.Fatalf("the original was not kept: %s", raw)
	}
}

func TestUnreadableFilesAreLeftAlone(t *testing.T) {
	for name, content := range map[string]string{
		"broken": "{broken", "empty": "", "newer": `{"version":3}`, "invalid": `{"routines":[{"id":"r"}],"workouts":[]}`,
	} {
		path := filepath.Join(t.TempDir(), "state.json")
		os.WriteFile(path, []byte(content), 0o600)
		if store, err := OpenStore(path, nil); err == nil {
			store.Close()
			t.Errorf("%s: opened", name)
		}
		if raw, _ := os.ReadFile(path); string(raw) != content {
			t.Errorf("%s: changed to %q", name, raw)
		}
	}
}

func TestOnlyOneServerUsesAFile(t *testing.T) {
	path := filepath.Join(t.TempDir(), "state.json")
	first := open(t, path)
	if second, err := OpenStore(path, nil); err == nil {
		second.Close()
		t.Fatal("two servers opened the same file")
	}
	first.Close()
	open(t, path)
}

func TestInvalidRecordsAreRefusedTogether(t *testing.T) {
	change := func(edit func(*Records)) Records {
		in := Records{Routines: []Routine{routine("r", "Pernas", 1)}, Workouts: []Workout{workout("w", 100)},
			Exercises: []Exercise{{ID: "custom-1", Name: "Meu", Muscle: "Costas", Equipment: "Barra", UpdatedAt: 1}}}
		edit(&in)
		return in
	}
	refused := map[string]Records{
		"routine without exercises": change(func(r *Records) { r.Routines[0].Exercises = nil }),
		"blank name":                change(func(r *Records) { r.Routines[0].Name = " " }),
		"long ID":                   change(func(r *Records) { r.Routines[0].ID = strings.Repeat("x", 101) }),
		"no date":                   change(func(r *Records) { r.Routines[0].UpdatedAt = 0 }),
		"unknown exercise":          change(func(r *Records) { r.Routines[0].Exercises[0].ExerciseID = "nope" }),
		"same exercise twice":       change(func(r *Records) { r.Routines[0].Exercises = slices.Repeat(r.Routines[0].Exercises, 2) }),
		"rep range backwards":       change(func(r *Records) { r.Routines[0].Exercises[0].RepsMax = 8 }),
		"long rest":                 change(func(r *Records) { r.Routines[0].Exercises[0].RestSeconds = 601 }),
		"same routine twice":        change(func(r *Records) { r.Routines = slices.Repeat(r.Routines, 2) }),
		"ends before it starts":     change(func(r *Records) { r.Workouts[0].EndedAt = 0 }),
		"no sets":                   change(func(r *Records) { r.Workouts[0].Sets = nil }),
		"set not done":              change(func(r *Records) { r.Workouts[0].Sets[0].Done = false }),
		"unknown kind":              change(func(r *Records) { r.Workouts[0].Sets[0].Kind = "drop" }),
		"negative load":             change(func(r *Records) { r.Workouts[0].Sets[0].Weight = -1 }),
		"no reps":                   change(func(r *Records) { r.Workouts[0].Sets[0].Reps = 0 }),
		"same set twice":            change(func(r *Records) { r.Workouts[0].Sets[0].ID = "b" }),
		"exercise without prefix":   change(func(r *Records) { r.Exercises[0].ID = "mine" }),
		"unknown muscle":            change(func(r *Records) { r.Exercises[0].Muscle = "Pescoço" }),
	}
	store := open(t, filepath.Join(t.TempDir(), "state.json"))
	for name, in := range refused {
		if _, err := store.Sync(in, 2); !errors.Is(err, errInvalid) {
			t.Errorf("%s: got %v", name, err)
		}
	}
	if store.state.Revision != 0 {
		t.Fatal("a refused sync changed something")
	}
	mustSync(t, store, change(func(*Records) {}))
}

func TestConcurrentClientsLoseNothing(t *testing.T) {
	store := open(t, filepath.Join(t.TempDir(), "state.json"))
	var group sync.WaitGroup
	for i := range 20 {
		group.Go(func() {
			if _, err := store.Sync(Records{Workouts: []Workout{workout(strconv.Itoa(i), 60)}}, 2); err != nil {
				t.Error(err)
			}
		})
	}
	group.Wait()
	if len(store.state.Workouts) != 20 || store.state.Revision != 20 {
		t.Fatalf("%d workouts at revision %d", len(store.state.Workouts), store.state.Revision)
	}
}
