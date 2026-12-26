package main

import (
	"encoding/json"
	"errors"
	"maps"
	"os"
	"slices"
	"strconv"
	"strings"
	"testing"
)

type mergeCase struct {
	Name          string            `json:"name"`
	Local         Records           `json:"local"`
	Remote        Records           `json:"remote"`
	Conflict      bool              `json:"conflict"`
	RoutineNames  map[string]string `json:"routineNames"`
	ExerciseNames map[string]string `json:"exerciseNames"`
	WorkoutIDs    []string          `json:"workoutIds"`
}

func loadCases(t *testing.T) (cases struct {
	ValidSets []struct {
		Weight, Reps string
		Valid        bool
	} `json:"validSets"`
	Merge []mergeCase `json:"merge"`
}) {
	t.Helper()
	raw, err := os.ReadFile("../contract/cases.json")
	if err == nil {
		err = json.Unmarshal(raw, &cases)
	}
	if err != nil || len(cases.Merge) == 0 || len(cases.ValidSets) == 0 {
		t.Fatalf("contract cases: %v", err)
	}
	return cases
}

func catalogIDs(t *testing.T) map[string]bool {
	t.Helper()
	raw, err := os.ReadFile("../shared/catalog.json")
	if err != nil {
		t.Fatal(err)
	}
	ids, err := exerciseIDs(raw)
	if err != nil || len(ids) != 100 {
		t.Fatalf("catalog: %d exercises, %v", len(ids), err)
	}
	return ids
}

func TestMergeFollowsTheContract(t *testing.T) {
	for _, c := range loadCases(t).Merge {
		t.Run(c.Name, func(t *testing.T) {
			merged, _, err := merge(State{Records: c.Local}, c.Remote, true)
			if c.Conflict {
				if !errors.Is(err, errConflict) {
					t.Fatalf("got %v, want a conflict", err)
				}
				return
			}
			if err != nil {
				t.Fatal(err)
			}
			routines, exercises, workouts := map[string]string{}, map[string]string{}, []string{}
			for _, r := range merged.Routines {
				routines[r.ID] = r.Name
			}
			for _, e := range merged.Exercises {
				exercises[e.ID] = e.Name
			}
			for _, w := range merged.Workouts {
				workouts = append(workouts, w.ID)
			}
			if !maps.Equal(routines, c.RoutineNames) || !maps.Equal(exercises, c.ExerciseNames) || !slices.Equal(workouts, c.WorkoutIDs) {
				t.Fatalf("got %v %v %v", routines, exercises, workouts)
			}
		})
	}
}

func TestLoadsFollowTheContract(t *testing.T) {
	for _, c := range loadCases(t).ValidSets {
		weight, weightErr := strconv.ParseFloat(strings.Replace(c.Weight, ",", ".", 1), 64)
		reps, repsErr := strconv.Atoi(c.Reps)
		if weightErr != nil || repsErr != nil {
			continue // Typed text that is not a number never becomes a record.
		}
		if validLoad(weight, reps) != c.Valid {
			t.Errorf("%s kg x %s: want valid=%v", c.Weight, c.Reps, c.Valid)
		}
	}
}

func TestEveryTemplateIsAValidRoutine(t *testing.T) {
	raw, err := os.ReadFile("../shared/routines.json")
	if err != nil {
		t.Fatal(err)
	}
	var templates []Routine
	if err := json.Unmarshal(raw, &templates); err != nil || len(templates) != 17 {
		t.Fatalf("%d templates, %v", len(templates), err)
	}
	ids := catalogIDs(t)
	records := Records{Routines: templates}
	if err := records.check(func(id string) bool { return ids[id] }); err != nil {
		t.Fatal(err)
	}
}
