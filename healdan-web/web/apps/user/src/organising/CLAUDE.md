# organising (healdan-web)

Folder rows, drags and Undo in the User app.

- In the app, folder rows select with documents (a plain click still opens a folder; Shift, Command, the arrow keys, Space and a right-click select), a drag's `ROWS_TYPE` payload carries folders with their kind and level, and every delete's toast has Undo (`@healdan/ui`'s `toastWithAction`, 10 s, F6 reaches it), which restores the items the delete answered with.
