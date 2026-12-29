import { javascript } from '@codemirror/lang-javascript'
import { StreamLanguage } from '@codemirror/language'
import { scala } from '@codemirror/legacy-modes/mode/clike'
import CodeMirror from '@uiw/react-codemirror'
import { useThemeStore } from '~store'

const LANGUAGES = { JAVASCRIPT: () => javascript(), SCALA: () => StreamLanguage.define(scala) }

export default function CodeEditor({ value, onChange, language, readOnly = false, label }) {
  const { themeMode } = useThemeStore()
  return (
    <CodeMirror
      value={value}
      onChange={onChange}
      theme={themeMode}
      readOnly={readOnly}
      height="420px"
      extensions={[LANGUAGES[language]()]}
      aria-label={label}
      className="overflow-hidden rounded-lg border border-solid border-gray-300 text-sm dark:border-gray-700"
    />
  )
}
