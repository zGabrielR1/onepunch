package main

import (
	"errors"
	"fmt"
	"math"
	"slices"
	"strings"
	"unicode/utf8"
)

// The records of contract/README.md. A field that has no value is left out.

type Exercise struct {
	ID          string `json:"id"`
	Name        string `json:"name"`
	Muscle      string `json:"muscle"`
	Equipment   string `json:"equipment"`
	Description string `json:"description"`
	UpdatedAt   int64  `json:"updatedAt"`
	Archived    bool   `json:"archived"`
}

type Spec struct {
	ExerciseID  string `json:"exerciseId"`
	Sets        int    `json:"sets"`
	Reps        int    `json:"reps"`
	RepsMax     int    `json:"repsMax,omitempty"`
	RestSeconds int    `json:"restSeconds"`
	Note        string `json:"note,omitempty"`
}

type Routine struct {
	ID        string `json:"id"`
	Name      string `json:"name"`
	Note      string `json:"note"`
	UpdatedAt int64  `json:"updatedAt"`
	Archived  bool   `json:"archived"`
	Exercises []Spec `json:"exercises"`
}

type Set struct {
	ID         string  `json:"id"`
	ExerciseID string  `json:"exerciseId"`
	Weight     float64 `json:"weight"`
	Reps       int     `json:"reps"`
	Done       bool    `json:"done"`
	Kind       string  `json:"kind,omitempty"`
}

type Workout struct {
	ID        string  `json:"id"`
	RoutineID *string `json:"routineId"`
	Title     string  `json:"title"`
	StartedAt int64   `json:"startedAt"`
	EndedAt   int64   `json:"endedAt"`
	UpdatedAt int64   `json:"updatedAt"`
	Note      string  `json:"note"`
	Sets      []Set   `json:"sets"`
}

type Records struct {
	Routines  []Routine  `json:"routines"`
	Workouts  []Workout  `json:"workouts"`
	Exercises []Exercise `json:"exercises"`
}

const (
	maxRoutines  = 500
	maxExercises = 500
	maxWorkouts  = 10_000
	maxWeight    = 2000
	maxReps      = 1000
)

var (
	muscles   = []string{"Peito", "Costas", "Pernas", "Ombros", "Braços", "Core"}
	equipment = []string{"Barra", "Halteres", "Máquina", "Polia", "Peso corporal"}
)

var errTooMany = errors.New("há registros demais")

func validID(id string) bool { return id != "" && len(id) <= 100 }

func between(value, low, high int) bool { return value >= low && value <= high }

// Version 1 counted bytes, so a stored name can be longer than the 80 letters that
// clients accept today. It has to keep syncing.
func validName(name string) bool { return strings.TrimSpace(name) != "" && len(name) <= 320 }

func validNote(note string, letters int) bool { return utf8.RuneCountInString(note) <= letters }

// check validates every record and settles the two values that can be written in
// more than one way, so that equal records also compare as equal.
func (r *Records) check(known func(exerciseID string) bool) error {
	if len(r.Routines) > maxRoutines || len(r.Workouts) > maxWorkouts || len(r.Exercises) > maxExercises {
		return errTooMany
	}
	seen := map[string]bool{}
	first := func(kind, id string) bool {
		key := kind + id
		if !validID(id) || seen[key] {
			return false
		}
		seen[key] = true
		return true
	}
	own := map[string]bool{}
	for _, e := range r.Exercises {
		if !first("exercise ", e.ID) || !strings.HasPrefix(e.ID, "custom-") || !validName(e.Name) || e.UpdatedAt < 1 ||
			!slices.Contains(muscles, e.Muscle) || !slices.Contains(equipment, e.Equipment) || !validNote(e.Description, 2000) {
			return fmt.Errorf("exercício inválido: %q", e.Name)
		}
		own[e.ID] = true
	}
	exists := func(id string) bool { return own[id] || known(id) }

	for _, routine := range r.Routines {
		if !first("routine ", routine.ID) || !validName(routine.Name) || !validNote(routine.Note, 2000) ||
			routine.UpdatedAt < 1 || !between(len(routine.Exercises), 1, 50) {
			return fmt.Errorf("rotina inválida: %q", routine.Name)
		}
		used := map[string]bool{}
		for _, spec := range routine.Exercises {
			if !exists(spec.ExerciseID) || used[spec.ExerciseID] || !between(spec.Sets, 1, 20) || !between(spec.Reps, 1, maxReps) ||
				(spec.RepsMax != 0 && !between(spec.RepsMax, spec.Reps+1, maxReps)) || !between(spec.RestSeconds, 0, 600) || !validNote(spec.Note, 200) {
				return fmt.Errorf("a rotina %q tem um exercício inválido", routine.Name)
			}
			used[spec.ExerciseID] = true
		}
	}
	for i := range r.Workouts {
		workout := &r.Workouts[i]
		if workout.RoutineID != nil && *workout.RoutineID == "" {
			workout.RoutineID = nil
		}
		if !first("workout ", workout.ID) || !validName(workout.Title) || !validNote(workout.Note, 2000) || workout.StartedAt < 1 ||
			workout.EndedAt < workout.StartedAt || workout.UpdatedAt < 1 || !between(len(workout.Sets), 1, 1000) {
			return fmt.Errorf("treino inválido: %q", workout.Title)
		}
		used := map[string]bool{}
		for j := range workout.Sets {
			set := &workout.Sets[j]
			if set.Weight == 0 {
				set.Weight = 0 // also turns -0 into 0
			}
			if !validID(set.ID) || used[set.ID] || !exists(set.ExerciseID) || !set.Done || !validLoad(set.Weight, set.Reps) ||
				(set.Kind != "" && set.Kind != "warmup") {
				return fmt.Errorf("o treino %q tem uma série inválida", workout.Title)
			}
			used[set.ID] = true
		}
	}
	return nil
}

func validLoad(weight float64, reps int) bool {
	return !math.IsNaN(weight) && weight >= 0 && weight <= maxWeight && between(reps, 1, maxReps)
}

// same reports whether two finished workouts have the same content. A version 1
// client never saw warm-ups, so for it they are ordinary sets.
func (w Workout) same(other Workout, withKind bool) bool {
	link := func(id *string) string {
		if id == nil {
			return ""
		}
		return *id
	}
	return w.ID == other.ID && link(w.RoutineID) == link(other.RoutineID) && w.Title == other.Title &&
		w.StartedAt == other.StartedAt && w.EndedAt == other.EndedAt && w.UpdatedAt == other.UpdatedAt && w.Note == other.Note &&
		slices.EqualFunc(w.Sets, other.Sets, func(a, b Set) bool {
			if !withKind {
				a.Kind, b.Kind = "", ""
			}
			return a == b
		})
}
