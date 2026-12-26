package main

import (
	"cmp"
	"encoding/json"
	"errors"
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
)

const formatVersion = 2

// State is what the data file holds. Version 1 files have no version field.
type State struct {
	Version  int   `json:"version"`
	Revision int64 `json:"revision"`
	Records
}

// Store keeps the records of one person in memory and in one file. The file is
// replaced as a whole, so it always holds a complete state.
type Store struct {
	mu      sync.Mutex
	path    string
	builtIn map[string]bool
	state   State
	lock    *os.File
}

var (
	errConflict = errors.New("conflict")
	errInvalid  = errors.New("invalid")
)

func OpenStore(path string, builtIn map[string]bool) (*Store, error) {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, err
	}
	lock, err := lockFile(path + ".lock")
	if err != nil {
		return nil, fmt.Errorf("%s is in use by another server: %w", path, err)
	}
	s := &Store{path: path, builtIn: builtIn, lock: lock, state: State{Version: formatVersion, Records: Records{
		Routines: []Routine{}, Workouts: []Workout{}, Exercises: []Exercise{},
	}}}
	raw, err := os.ReadFile(path)
	if errors.Is(err, fs.ErrNotExist) {
		return s, nil
	}
	if err == nil {
		err = s.read(raw)
	}
	if err != nil {
		s.Close()
		return nil, fmt.Errorf("cannot read %s, and it was left as it is: %w", path, err)
	}
	return s, nil
}

func (s *Store) read(raw []byte) error {
	stored := State{Version: 1}
	if err := json.Unmarshal(raw, &stored); err != nil {
		return err
	}
	if stored.Version > formatVersion {
		return fmt.Errorf("it was written by a newer server (version %d)", stored.Version)
	}
	if err := stored.check(s.known); err != nil {
		return err
	}
	stored.Routines = slices.Concat([]Routine{}, stored.Routines)
	stored.Workouts = slices.Concat([]Workout{}, stored.Workouts)
	stored.Exercises = slices.Concat([]Exercise{}, stored.Exercises)
	s.state = stored
	return nil
}

func (s *Store) Close() error { return s.lock.Close() }

func (s *Store) known(exerciseID string) bool {
	return s.builtIn[exerciseID] || slices.ContainsFunc(s.state.Exercises, func(e Exercise) bool { return e.ID == exerciseID })
}

// Sync merges what a client sent and returns everything. Either all of it is
// stored or nothing is. It takes ownership of the records it is given.
func (s *Store) Sync(in Records, contract int) (State, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := in.check(s.known); err != nil {
		return State{}, fmt.Errorf("%w: %w", errInvalid, err)
	}
	next, changed, err := merge(s.state, in, contract >= 2)
	if err != nil {
		return State{}, err
	}
	if changed {
		next.Revision++
		if err := s.save(next); err != nil {
			return State{}, err
		}
		s.state = next
	}
	return s.state, nil
}

func merge(current State, in Records, withKind bool) (State, bool, error) {
	next := State{Version: formatVersion, Revision: current.Revision}
	workouts, changed := slices.Clone(current.Workouts), false
	index := map[string]int{}
	for i, workout := range workouts {
		index[workout.ID] = i
	}
	for _, workout := range in.Workouts {
		i, exists := index[workout.ID]
		if exists && !workouts[i].same(workout, withKind) {
			return State{}, false, fmt.Errorf("%w: %q", errConflict, workouts[i].Title)
		}
		if !exists {
			workouts, changed = append(workouts, workout), true
		}
	}
	slices.SortFunc(workouts, func(a, b Workout) int {
		return cmp.Or(cmp.Compare(b.EndedAt, a.EndedAt), cmp.Compare(b.StartedAt, a.StartedAt), strings.Compare(a.ID, b.ID))
	})
	next.Workouts = workouts

	routines, newRoutines := newer(current.Routines, in.Routines, func(r Routine) (string, int64) { return r.ID, r.UpdatedAt })
	exercises, newExercises := newer(current.Exercises, in.Exercises, func(e Exercise) (string, int64) { return e.ID, e.UpdatedAt })
	next.Routines, next.Exercises = routines, exercises
	if len(next.Routines) > maxRoutines || len(next.Workouts) > maxWorkouts || len(next.Exercises) > maxExercises {
		return State{}, false, fmt.Errorf("%w: %w", errInvalid, errTooMany)
	}
	return next, changed || newRoutines || newExercises, nil
}

// newer keeps the later edit of each record. A tie keeps what was already here.
func newer[T any](current, incoming []T, key func(T) (string, int64)) ([]T, bool) {
	merged, changed := slices.Clone(current), false
	index := map[string]int{}
	for i, record := range merged {
		id, _ := key(record)
		index[id] = i
	}
	for _, record := range incoming {
		id, updated := key(record)
		i, exists := index[id]
		if !exists {
			merged, changed = append(merged, record), true
		} else if _, before := key(merged[i]); updated > before {
			merged[i], changed = record, true
		}
	}
	slices.SortFunc(merged, func(a, b T) int {
		left, _ := key(a)
		right, _ := key(b)
		return strings.Compare(left, right)
	})
	return merged, changed
}

func (s *Store) save(next State) error {
	raw, err := json.MarshalIndent(next, "", "  ")
	if err != nil {
		return err
	}
	if s.state.Version < formatVersion {
		if err := keepOriginal(s.path, s.path+".v1"); err != nil {
			return fmt.Errorf("keep the version 1 file: %w", err)
		}
	}
	return writeFile(s.path, raw)
}

// keepOriginal copies the old file once, before it is replaced for the first time.
func keepOriginal(path, copyPath string) error {
	if _, err := os.Stat(copyPath); err == nil {
		return nil
	}
	raw, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	return writeFile(copyPath, raw)
}

// writeFile replaces a file in one step: readers see the old content or the new.
func writeFile(path string, raw []byte) error {
	folder := filepath.Dir(path)
	file, err := os.CreateTemp(folder, ".state-*")
	if err != nil {
		return err
	}
	defer os.Remove(file.Name())
	_, err = file.Write(raw)
	if err == nil {
		err = file.Sync()
	}
	if err := errors.Join(err, file.Close()); err != nil {
		return err
	}
	if err := os.Rename(file.Name(), path); err != nil {
		return err
	}
	// Makes the rename itself survive a power cut where the system supports it.
	if dir, err := os.Open(folder); err == nil {
		_ = dir.Sync()
		dir.Close()
	}
	return nil
}
