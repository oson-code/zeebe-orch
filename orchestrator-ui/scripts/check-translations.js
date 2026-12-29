/** Fails when the UI uses a text that a language lacks, or when a text is not used any more. */
import { globSync, readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

const LANGUAGES = ['en', 'uz', 'ru']
const at = (path) => fileURLToPath(new URL(path, import.meta.url))

/** "a","b ""c""" becomes ['a', 'b "c"']. The texts have no line breaks. */
const parseLine = (line) => [...line.matchAll(/(?:^|,)(?:"((?:[^"]|"")*)"|([^,]*))/g)].map(([, quoted, plain]) => quoted?.replaceAll('""', '"') ?? plain)

const read = (language) =>
  new Map(
    readFileSync(at(`../../dispatch-ledger/src/main/resources/db/changelog/data/0009-messages-${language}.csv`), 'utf8')
      .trim()
      .split('\n')
      .slice(1)
      .map(parseLine)
      .map(([, , key, value]) => [key, value]),
  )

const placeholders = (text) => (text.match(/\{\{\w+\}\}/g) ?? []).toSorted().join()

const source = globSync('**/*.{js,jsx}', { cwd: at('../src') })
  .map((file) => readFileSync(at(`../src/${file}`), 'utf8'))
  .join('\n')
const fixed = new Set([...source.matchAll(/'(d\.[\w.]+)'/g)].map(([, key]) => key))
// `d.state.${state}` stands for every key that begins with d.state.
const patterns = [...source.matchAll(/`(d\.[\w.]+)\$\{(?:[^}]|\}(?=[^`]*\}))*\}([\w.]*)`/g)].map(([, start, end]) => new RegExp(`^${RegExp.escape(start)}\\w+${RegExp.escape(end)}$`))

const texts = Object.fromEntries(LANGUAGES.map((language) => [language, read(language)]))
const problems = [
  ...LANGUAGES.flatMap((language) => [...fixed].filter((key) => !texts[language].get(key)).map((key) => `${language}: ${key} is missing`)),
  ...LANGUAGES.flatMap((language) => [...texts.en.keys()].filter((key) => !texts[language].get(key)).map((key) => `${language}: ${key} is missing`)),
  ...[...texts.en].flatMap(([key, text]) => LANGUAGES.filter((language) => placeholders(texts[language].get(key) ?? '') !== placeholders(text)).map((language) => `${language}: ${key} has other placeholders`)),
  ...[...texts.en.keys()].filter((key) => !fixed.has(key) && !patterns.some((pattern) => pattern.test(key))).map((key) => `${key} is not used`),
]
const unique = [...new Set(problems)]
console.log(unique.length === 0 ? `${texts.en.size} texts in ${LANGUAGES.length} languages` : unique.join('\n'))
process.exitCode = unique.length === 0 ? 0 : 1
