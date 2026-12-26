import { useState } from "react";
import { useApp } from "../app.mjs";
import { EQUIPMENT, GROUPS } from "../domain/catalog.mjs";
import { Button, Field, Sheet } from "./base.jsx";

const Options = ({ values, empty }) => (
  <>
    <option value="">{empty}</option>
    {values.map((value) => (
      <option key={value}>{value}</option>
    ))}
  </>
);

/** Creates or edits one of the user's own exercises. */
export function ExerciseForm({ exercise = {}, onClose, onSaved }) {
  const { store } = useApp();
  const [form, setForm] = useState({ name: "", muscle: "", equipment: "", description: "", ...exercise });
  const [problem, setProblem] = useState(null);
  const field = (name) => ({
    value: form[name],
    onChange: (event) => setForm({ ...form, [name]: event.target.value }),
  });
  const save = () => {
    try {
      const saved = store.saveExercise(form);
      onClose();
      onSaved?.(saved);
    } catch (error) {
      setProblem(error.message);
    }
  };
  return (
    <Sheet
      title={exercise.id ? "Editar exercício" : "Criar exercício"}
      onClose={onClose}
      footer={
        <Button kind="primary" onClick={save}>
          Salvar exercício
        </Button>
      }
    >
      <Field label="Nome" error={problem}>
        {(props) => <input {...props} {...field("name")} maxLength={80} autoComplete="off" />}
      </Field>
      <Field label="Grupo muscular">
        {(props) => (
          <select {...props} {...field("muscle")}>
            <Options values={GROUPS} empty="Escolha" />
          </select>
        )}
      </Field>
      <Field label="Equipamento" hint="Define como a carga é registrada e se a barra aparece com as anilhas.">
        {(props) => (
          <select {...props} {...field("equipment")}>
            <Options values={EQUIPMENT} empty="Escolha" />
          </select>
        )}
      </Field>
      <Field label="Como fazer (opcional)">
        {(props) => <textarea {...props} {...field("description")} rows={3} maxLength={500} />}
      </Field>
    </Sheet>
  );
}
