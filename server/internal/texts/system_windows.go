package texts

import "golang.org/x/sys/windows"

// system 是 Windows 的显示语言。
func system() string {
	l, err := windows.GetUserPreferredUILanguages(windows.MUI_LANGUAGE_NAME)
	if err != nil || len(l) == 0 {
		return English
	}
	return l[0]
}
